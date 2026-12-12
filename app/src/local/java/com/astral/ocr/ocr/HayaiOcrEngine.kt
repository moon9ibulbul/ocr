package com.astral.ocr.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * ONNX Runtime inference engine for Hayai OCR v2.5 Nova (vision + decoder + tokenizer).
 *
 * Tensor contract:
 *   vision:
 *     in:  p_grid        int64[2]                (patchRows, patchCols)
 *          pixel_values  float32[1, N, 768]      N = rows * cols, 16x16x3 RGB in (dy, dx, c) order
 *     out: features      float32[1, N, 768]
 *
 *   decoder:
 *     in:  vision        float32[1, M, 3072]     2x2 pixel-unshuffled features (M = 0 on decode step)
 *          tokens        int64[1, T]             [[BOS=16001]] on prefill, [[lastToken]] on step
 *          cos, sin      float32[1, M+T, 32]     2D mRoPE tables
 *          mask          float32[1, 1, M+T, L+M+T] additive attention mask
 *          past          float32[24, 1, 2, L, 64]  KV cache (L = 0 on prefill)
 *     out: logits        float32[1, 16004]
 *          present       float32[24, 1, 2, L+M+T, 64]
 */
class HayaiOcrEngine(private val modelManager: LocalModelManager) {

    companion object {
        private const val TAG = "HayaiOcrEngine"
        const val DEFAULT_MAX_PATCHES = 128
        const val MIN_MAX_PATCHES = 16
        const val MAX_MAX_PATCHES = 1024

        private const val PATCH_SIZE = 16
        private const val VISION_DIM = 768
        private const val PROJECTOR_DIM = VISION_DIM * 4 // 3072
        private const val ROPE_HALF_DIM = 32
        private const val ROPE_FREQ_COUNT = 16
        private const val ROPE_THETA = 10000.0
        private const val KV_LAYERS_X2 = 24L
        private const val KV_HEADS = 2L
        private const val KV_HEAD_DIM = 64L
        private const val MAX_NEW_TOKENS = 256
        private const val MASK_NEG_INF = -1e9f

        private val INV_FREQS: DoubleArray = DoubleArray(ROPE_FREQ_COUNT) { k ->
            1.0 / ROPE_THETA.pow((2.0 * k) / ROPE_HALF_DIM.toDouble())
        }
    }

    private val lock = Any()
    @Volatile
    private var visionSession: OrtSession? = null
    @Volatile
    private var decoderSession: OrtSession? = null
    @Volatile
    private var tokenizer: HayaiTokenizer? = null

    private fun ensureLoaded() {
        if (visionSession != null && decoderSession != null && tokenizer != null) return
        synchronized(lock) {
            if (visionSession != null && decoderSession != null && tokenizer != null) return
            val visionFile = modelManager.visionModelFile
            val decoderFile = modelManager.decoderModelFile
            val tokFile = modelManager.tokenizerFile
            require(visionFile.exists() && visionFile.length() > 0L) { "Model Hayai OCR Vision belum diunduh." }
            require(decoderFile.exists() && decoderFile.length() > 0L) { "Model Hayai OCR Decoder belum diunduh." }
            require(tokFile.exists() && tokFile.length() > 0L) { "Tokenizer Hayai OCR belum diunduh." }

            val env = OrtEnvironment.getEnvironment()
            val numCores = Runtime.getRuntime().availableProcessors()
            val optimalThreads = (numCores / 2).coerceIn(1, 4)

            if (visionSession == null) {
                val opts = OrtSession.SessionOptions().apply {
                    try {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setInterOpNumThreads(optimalThreads)
                        setIntraOpNumThreads(optimalThreads)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to configure vision session options", e)
                    }
                }
                visionSession = env.createSession(visionFile.absolutePath, opts)
            }
            if (decoderSession == null) {
                val opts = OrtSession.SessionOptions().apply {
                    try {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setInterOpNumThreads(optimalThreads)
                        setIntraOpNumThreads(optimalThreads)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to configure decoder session options", e)
                    }
                }
                decoderSession = env.createSession(decoderFile.absolutePath, opts)
            }
            if (tokenizer == null) {
                tokenizer = HayaiTokenizer.load(tokFile)
            }
        }
    }

    fun close() {
        synchronized(lock) {
            try { visionSession?.close() } catch (_: Exception) {}
            try { decoderSession?.close() } catch (_: Exception) {}
            visionSession = null
            decoderSession = null
            tokenizer = null
        }
    }

    suspend fun recognize(
        crop: Bitmap,
        maxPatches: Int = DEFAULT_MAX_PATCHES
    ): String = withContext(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        ensureLoaded()

        val vSession = visionSession!!
        val dSession = decoderSession!!
        val tok = tokenizer!!
        val env = OrtEnvironment.getEnvironment()

        val safeMaxPatches = maxPatches.coerceIn(MIN_MAX_PATCHES, MAX_MAX_PATCHES)

        // 1. SigLIP2 NaFlex resize
        val (targetHeight, targetWidth) = getImageSizeForMaxNumPatches(
            imageHeight = crop.height,
            imageWidth = crop.width,
            patchSize = PATCH_SIZE,
            maxNumPatches = safeMaxPatches
        )
        val patchRows = targetHeight / PATCH_SIZE
        val patchCols = targetWidth / PATCH_SIZE
        val numPatches = patchRows * patchCols

        val resized = if (crop.width == targetWidth && crop.height == targetHeight) {
            crop
        } else {
            Bitmap.createScaledBitmap(crop, targetWidth, targetHeight, true)
        }

        val visionFeatures: FloatArray
        try {
            val pixelBuffer = extractPatches(resized, patchRows, patchCols)
            visionFeatures = runVisionEncoder(env, vSession, patchRows, patchCols, numPatches, pixelBuffer)
        } finally {
            if (resized != crop) {
                resized.recycle()
            }
        }

        // 2. 2x2 pixel-unshuffle with replicate padding to even sides
        val ho = (patchRows + 1) / 2
        val wo = (patchCols + 1) / 2
        val mVision = ho * wo
        val unshuffled = pixelUnshuffle2x2(visionFeatures, patchRows, patchCols, ho, wo)

        // 3. Autoregressive greedy decoding
        val generatedIds = ArrayList<Int>(32)

        // Prefill step: vision [1, M, 3072], tokens [[BOS]], past [24, 1, 2, 0, 64]
        val prefillSeqLen = mVision + 1
        val (prefillCos, prefillSin) = buildPrefillRope(ho, wo)
        val prefillMask = buildPrefillMask(mVision)

        var pastBuffer: FloatBuffer
        var pastLen: Int
        var nextToken: Int

        run {
            val visionTensor = OnnxTensor.createTensor(
                env,
                unshuffled,
                longArrayOf(1L, mVision.toLong(), PROJECTOR_DIM.toLong())
            )
            val tokensTensor = OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(longArrayOf(HayaiTokenizer.BOS_TOKEN_ID.toLong())),
                longArrayOf(1L, 1L)
            )
            val cosTensor = OnnxTensor.createTensor(
                env,
                prefillCos,
                longArrayOf(1L, prefillSeqLen.toLong(), ROPE_HALF_DIM.toLong())
            )
            val sinTensor = OnnxTensor.createTensor(
                env,
                prefillSin,
                longArrayOf(1L, prefillSeqLen.toLong(), ROPE_HALF_DIM.toLong())
            )
            val maskTensor = OnnxTensor.createTensor(
                env,
                prefillMask,
                longArrayOf(1L, 1L, prefillSeqLen.toLong(), prefillSeqLen.toLong())
            )
            val emptyPastTensor = OnnxTensor.createTensor(
                env,
                FloatBuffer.allocate(0),
                longArrayOf(KV_LAYERS_X2, 1L, KV_HEADS, 0L, KV_HEAD_DIM)
            )

            var result: OrtSession.Result? = null
            try {
                result = dSession.run(
                    mapOf(
                        "vision" to visionTensor,
                        "tokens" to tokensTensor,
                        "cos" to cosTensor,
                        "sin" to sinTensor,
                        "mask" to maskTensor,
                        "past" to emptyPastTensor
                    )
                )
                nextToken = argmaxLogits(result[0] as OnnxTensor)
                pastBuffer = copyFloatBuffer(result[1] as OnnxTensor)
                pastLen = prefillSeqLen
            } finally {
                try { result?.close() } catch (_: Exception) {}
                visionTensor.close()
                tokensTensor.close()
                cosTensor.close()
                sinTensor.close()
                maskTensor.close()
                emptyPastTensor.close()
            }
        }

        val emptyVisionTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.allocate(0),
            longArrayOf(1L, 0L, PROJECTOR_DIM.toLong())
        )

        try {
            var step = 1
            while (step <= MAX_NEW_TOKENS && !tok.isEos(nextToken) && nextToken != 0 && nextToken != 16000) {
                currentCoroutineContext().ensureActive()
                generatedIds.add(nextToken)

                val (stepCos, stepSin) = buildStepRope(step)
                val stepMask = allocDirectFloatBuffer(pastLen + 1) // all zeros

                val tokensTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(longArrayOf(nextToken.toLong())),
                    longArrayOf(1L, 1L)
                )
                val cosTensor = OnnxTensor.createTensor(
                    env,
                    stepCos,
                    longArrayOf(1L, 1L, ROPE_HALF_DIM.toLong())
                )
                val sinTensor = OnnxTensor.createTensor(
                    env,
                    stepSin,
                    longArrayOf(1L, 1L, ROPE_HALF_DIM.toLong())
                )
                val maskTensor = OnnxTensor.createTensor(
                    env,
                    stepMask,
                    longArrayOf(1L, 1L, 1L, (pastLen + 1).toLong())
                )
                val pastTensor = OnnxTensor.createTensor(
                    env,
                    pastBuffer,
                    longArrayOf(KV_LAYERS_X2, 1L, KV_HEADS, pastLen.toLong(), KV_HEAD_DIM)
                )

                var result: OrtSession.Result? = null
                try {
                    result = dSession.run(
                        mapOf(
                            "vision" to emptyVisionTensor,
                            "tokens" to tokensTensor,
                            "cos" to cosTensor,
                            "sin" to sinTensor,
                            "mask" to maskTensor,
                            "past" to pastTensor
                        )
                    )
                    nextToken = argmaxLogits(result[0] as OnnxTensor)
                    pastBuffer = copyFloatBuffer(result[1] as OnnxTensor)
                    pastLen += 1
                } finally {
                    try { result?.close() } catch (_: Exception) {}
                    tokensTensor.close()
                    cosTensor.close()
                    sinTensor.close()
                    maskTensor.close()
                    pastTensor.close()
                }
                step++
            }
        } finally {
            emptyVisionTensor.close()
        }

        tok.decode(generatedIds).trim()
    }

    private fun runVisionEncoder(
        env: OrtEnvironment,
        session: OrtSession,
        patchRows: Int,
        patchCols: Int,
        numPatches: Int,
        pixelBuffer: FloatBuffer
    ): FloatArray {
        val inputNames = session.inputNames
        val gridName = inputNames.find { it.contains("grid", ignoreCase = true) } ?: "p_grid"
        val pixelName = inputNames.find { it.contains("pixel", ignoreCase = true) } ?: "pixel_values"

        val gridTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(longArrayOf(patchRows.toLong(), patchCols.toLong())),
            longArrayOf(2L)
        )
        val pixelTensor = OnnxTensor.createTensor(
            env,
            pixelBuffer,
            longArrayOf(1L, numPatches.toLong(), VISION_DIM.toLong())
        )

        var result: OrtSession.Result? = null
        try {
            result = session.run(
                mapOf(
                    gridName to gridTensor,
                    pixelName to pixelTensor
                )
            )
            val featuresTensor = result[0] as OnnxTensor
            val fb = featuresTensor.floatBuffer
            val out = FloatArray(fb.remaining())
            fb.get(out)
            return out
        } finally {
            try { result?.close() } catch (_: Exception) {}
            gridTensor.close()
            pixelTensor.close()
        }
    }

    /**
     * Exact port of HuggingFace Siglip2ImageProcessor.get_image_size_for_max_num_patches.
     */
    private fun getImageSizeForMaxNumPatches(
        imageHeight: Int,
        imageWidth: Int,
        patchSize: Int,
        maxNumPatches: Int,
        eps: Double = 1e-5
    ): Pair<Int, Int> {
        fun getScaledSize(scale: Double, size: Int): Int {
            val scaled = ceil((size * scale) / patchSize) * patchSize
            return max(patchSize, scaled.toInt())
        }

        var scaleMin = eps / 10.0
        var scaleMax = 100.0
        while ((scaleMax - scaleMin) >= eps) {
            val scale = (scaleMin + scaleMax) / 2.0
            val targetH = getScaledSize(scale, imageHeight)
            val targetW = getScaledSize(scale, imageWidth)
            val numPatches = (targetH / patchSize) * (targetW / patchSize)
            if (numPatches <= maxNumPatches) {
                scaleMin = scale
            } else {
                scaleMax = scale
            }
        }
        val finalH = getScaledSize(scaleMin, imageHeight)
        val finalW = getScaledSize(scaleMin, imageWidth)
        return finalH to finalW
    }

    /**
     * Converts resized RGB bitmap into SigLIP2 patches [1, patchRows * patchCols, 768]
     * with per-patch layout (dy, dx, channel) and normalization (v/255 - 0.5) / 0.5.
     */
    private fun extractPatches(bitmap: Bitmap, patchRows: Int, patchCols: Int): FloatBuffer {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val numPatches = patchRows * patchCols
        val buffer = allocDirectFloatBuffer(numPatches * VISION_DIM)

        var outIdx = 0
        for (pr in 0 until patchRows) {
            val yBase = pr * PATCH_SIZE
            for (pc in 0 until patchCols) {
                val xBase = pc * PATCH_SIZE
                for (dy in 0 until PATCH_SIZE) {
                    val rowOffset = (yBase + dy) * width + xBase
                    for (dx in 0 until PATCH_SIZE) {
                        val px = pixels[rowOffset + dx]
                        val r = ((px shr 16) and 0xFF) / 127.5f - 1.0f
                        val g = ((px shr 8) and 0xFF) / 127.5f - 1.0f
                        val b = (px and 0xFF) / 127.5f - 1.0f
                        buffer.put(outIdx++, r)
                        buffer.put(outIdx++, g)
                        buffer.put(outIdx++, b)
                    }
                }
            }
        }
        buffer.rewind()
        return buffer
    }

    /**
     * Replicate-pads (patchRows, patchCols) to even dimensions and applies 2x2 pixel-unshuffle:
     * output channel index = c * 4 + dy * 2 + dx.
     */
    private fun pixelUnshuffle2x2(
        features: FloatArray,
        patchRows: Int,
        patchCols: Int,
        ho: Int,
        wo: Int
    ): FloatBuffer {
        val m = ho * wo
        val out = allocDirectFloatBuffer(m * PROJECTOR_DIM)
        var tokenIdx = 0
        for (oy in 0 until ho) {
            val sy0 = min(oy * 2, patchRows - 1)
            val sy1 = min(oy * 2 + 1, patchRows - 1)
            for (ox in 0 until wo) {
                val sx0 = min(ox * 2, patchCols - 1)
                val sx1 = min(ox * 2 + 1, patchCols - 1)

                val base00 = (sy0 * patchCols + sx0) * VISION_DIM
                val base01 = (sy0 * patchCols + sx1) * VISION_DIM
                val base10 = (sy1 * patchCols + sx0) * VISION_DIM
                val base11 = (sy1 * patchCols + sx1) * VISION_DIM

                val outBase = tokenIdx * PROJECTOR_DIM
                for (c in 0 until VISION_DIM) {
                    val dst = outBase + c * 4
                    out.put(dst, features[base00 + c])
                    out.put(dst + 1, features[base01 + c])
                    out.put(dst + 2, features[base10 + c])
                    out.put(dst + 3, features[base11 + c])
                }
                tokenIdx++
            }
        }
        out.rewind()
        return out
    }

    /**
     * 2D mRoPE tables for prefill: M vision tokens at (oy, ox) + 1 BOS text token at t=0.
     */
    private fun buildPrefillRope(ho: Int, wo: Int): Pair<FloatBuffer, FloatBuffer> {
        val seqLen = ho * wo + 1
        val cosBuf = allocDirectFloatBuffer(seqLen * ROPE_HALF_DIM)
        val sinBuf = allocDirectFloatBuffer(seqLen * ROPE_HALF_DIM)

        var idx = 0
        for (oy in 0 until ho) {
            for (ox in 0 until wo) {
                for (k in 0 until ROPE_FREQ_COUNT) {
                    val angY = oy * INV_FREQS[k]
                    cosBuf.put(idx + k, cos(angY).toFloat())
                    sinBuf.put(idx + k, sin(angY).toFloat())

                    val angX = ox * INV_FREQS[k]
                    cosBuf.put(idx + ROPE_FREQ_COUNT + k, cos(angX).toFloat())
                    sinBuf.put(idx + ROPE_FREQ_COUNT + k, sin(angX).toFloat())
                }
                idx += ROPE_HALF_DIM
            }
        }

        // BOS text token at t = 0 -> cos(0)=1, sin(0)=0
        for (k in 0 until ROPE_HALF_DIM) {
            cosBuf.put(idx + k, 1.0f)
            sinBuf.put(idx + k, 0.0f)
        }
        cosBuf.rewind()
        sinBuf.rewind()
        return cosBuf to sinBuf
    }

    /**
     * 1D text RoPE table for decode step t (duplicated across y/x axes: [t*f, t*f]).
     */
    private fun buildStepRope(t: Int): Pair<FloatBuffer, FloatBuffer> {
        val cosBuf = allocDirectFloatBuffer(ROPE_HALF_DIM)
        val sinBuf = allocDirectFloatBuffer(ROPE_HALF_DIM)
        for (k in 0 until ROPE_FREQ_COUNT) {
            val ang = t * INV_FREQS[k]
            val c = cos(ang).toFloat()
            val s = sin(ang).toFloat()
            cosBuf.put(k, c)
            cosBuf.put(ROPE_FREQ_COUNT + k, c)
            sinBuf.put(k, s)
            sinBuf.put(ROPE_FREQ_COUNT + k, s)
        }
        cosBuf.rewind()
        sinBuf.rewind()
        return cosBuf to sinBuf
    }

    /**
     * Additive block-causal mask [1, 1, M+1, M+1] for prefill:
     * vision rows (0 until M) attend to all vision cols (0 until M) but NOT to BOS (col M).
     * BOS row (M) attends to all cols (0..M).
     */
    private fun buildPrefillMask(mVision: Int): FloatBuffer {
        val s = mVision + 1
        val mask = allocDirectFloatBuffer(s * s)
        for (row in 0 until mVision) {
            mask.put(row * s + mVision, MASK_NEG_INF)
        }
        mask.rewind()
        return mask
    }

    private fun argmaxLogits(logitsTensor: OnnxTensor): Int {
        val fb = logitsTensor.floatBuffer
        val count = fb.remaining()
        var bestIdx = 0
        var bestVal = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val v = fb.get(i)
            if (v > bestVal) {
                bestVal = v
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun copyFloatBuffer(tensor: OnnxTensor): FloatBuffer {
        val src = tensor.floatBuffer
        val count = src.remaining()
        val dst = allocDirectFloatBuffer(count)
        dst.put(src)
        dst.rewind()
        return dst
    }

    private fun allocDirectFloatBuffer(floatCount: Int): FloatBuffer {
        return ByteBuffer
            .allocateDirect(floatCount * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }
}
