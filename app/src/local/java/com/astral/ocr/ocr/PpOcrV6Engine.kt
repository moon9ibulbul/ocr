package com.astral.ocr.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * ONNX Runtime inference engine for PP-OCRv6 Small (manga_det_v0.2 + manga_rec_v0.2 + dictionary).
 *
 * Designed to run on each text region cropped by LocalTextDetector (detector-v4-s_int8):
 * 1. Detect individual text lines inside the cropped region using manga_det_v0.2.onnx (DBNet).
 * 2. Sort lines in reading order (horizontal top-to-bottom/left-to-right or vertical right-to-left).
 * 3. Recognize each line using manga_rec_v0.2.onnx (CTC greedy decode, fixed height 48, BGR).
 * 4. Rejoin the recognized lines back into a single text block for the bubble/region.
 */
class PpOcrV6Engine(private val modelManager: LocalModelManager) {

    companion object {
        private const val TAG = "PpOcrV6Engine"

        // Detection parameters (PP-OCRv6 DB contract)
        private const val MAX_DET_SIDE_LEN = 960
        private const val DET_BINARIZE_THRESH = 0.2f
        private const val DET_BOX_THRESH = 0.45f
        private const val DET_MIN_BOX_SIDE = 3
        private const val DET_MIN_BOX_AREA = 10
        private const val DET_UNCLIP_RATIO = 1.5f

        // ImageNet mean/std used by PP-OCRv6 NormalizeImage (applied in BGR order)
        private const val DET_MEAN_0 = 0.485f
        private const val DET_MEAN_1 = 0.456f
        private const val DET_MEAN_2 = 0.406f
        private const val DET_STD_0 = 0.229f
        private const val DET_STD_1 = 0.224f
        private const val DET_STD_2 = 0.225f

        // Recognition parameters (PP-OCRv6 Small CTC)
        private const val REC_HEIGHT = 48
        private const val REC_MIN_WIDTH = 16
        private const val REC_MAX_WIDTH = 2048
        private const val VERTICAL_ASPECT_RATIO = 1.5f
    }

    private val lock = Any()
    @Volatile
    private var detSession: OrtSession? = null
    @Volatile
    private var recSession: OrtSession? = null
    @Volatile
    private var dictionary: List<String>? = null

    private fun ensureLoaded() {
        if (detSession != null && recSession != null && dictionary != null) return
        synchronized(lock) {
            if (detSession != null && recSession != null && dictionary != null) return

            val detFile = modelManager.ppOcrDetModelFile
            val recFile = modelManager.ppOcrRecModelFile
            val dictFile = modelManager.ppOcrDictFile

            require(detFile.exists() && detFile.length() > 0L) {
                "Model PP-OCRv6 Small Det (manga_det) belum diunduh."
            }
            require(recFile.exists() && recFile.length() > 0L) {
                "Model PP-OCRv6 Small Rec (manga_rec) belum diunduh."
            }
            require(dictFile.exists() && dictFile.length() > 0L) {
                "Kamus PP-OCRv6 Small belum diunduh."
            }

            val env = OrtEnvironment.getEnvironment()
            val numCores = Runtime.getRuntime().availableProcessors()
            val optimalThreads = (numCores / 2).coerceIn(1, 4)

            if (detSession == null) {
                val opts = OrtSession.SessionOptions().apply {
                    try {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setInterOpNumThreads(optimalThreads)
                        setIntraOpNumThreads(optimalThreads)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to configure PP-OCR det session options", e)
                    }
                }
                detSession = env.createSession(detFile.absolutePath, opts)
            }

            if (recSession == null) {
                val opts = OrtSession.SessionOptions().apply {
                    try {
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                        setInterOpNumThreads(optimalThreads)
                        setIntraOpNumThreads(optimalThreads)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to configure PP-OCR rec session options", e)
                    }
                }
                recSession = env.createSession(recFile.absolutePath, opts)
            }

            if (dictionary == null) {
                dictionary = dictFile.readLines(Charsets.UTF_8)
            }
        }
    }

    fun close() {
        synchronized(lock) {
            try { detSession?.close() } catch (_: Exception) {}
            try { recSession?.close() } catch (_: Exception) {}
            detSession = null
            recSession = null
            dictionary = null
        }
    }

    suspend fun recognize(crop: Bitmap): String = withContext(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        ensureLoaded()

        val activeDetSession = detSession
            ?: throw IllegalStateException("Sesi deteksi PP-OCRv6 belum siap.")
        val activeRecSession = recSession
            ?: throw IllegalStateException("Sesi rekognisi PP-OCRv6 belum siap.")
        val activeDict = dictionary
            ?: throw IllegalStateException("Kamus PP-OCRv6 belum siap.")
        val env = OrtEnvironment.getEnvironment()

        // 1. Detect individual text lines within the bubble/region crop using manga_det
        val lineBoxes = detectLines(env, activeDetSession, crop)
        if (lineBoxes.isEmpty()) {
            // Fallback: recognize the whole crop directly if line detector found no sub-boxes
            return@withContext recognizeLineBitmap(env, activeRecSession, activeDict, crop).trim()
        }

        // 2. Recognize each detected line and collect non-empty results
        val recognizedLines = mutableListOf<String>()
        for (box in lineBoxes) {
            currentCoroutineContext().ensureActive()
            val lineCrop = cropLine(crop, box) ?: continue
            val text = try {
                recognizeLineBitmap(env, activeRecSession, activeDict, lineCrop)
            } finally {
                if (lineCrop != crop) {
                    lineCrop.recycle()
                }
            }
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                recognizedLines.add(trimmed)
            }
        }

        if (recognizedLines.isEmpty()) {
            return@withContext recognizeLineBitmap(env, activeRecSession, activeDict, crop).trim()
        }

        // 3. Rejoin recognized lines into a single block
        joinRecognizedLines(recognizedLines)
    }

    private fun detectLines(
        env: OrtEnvironment,
        session: OrtSession,
        crop: Bitmap
    ): List<RectF> {
        val origW = crop.width
        val origH = crop.height
        if (origW < 2 || origH < 2) return emptyList()

        val maxSide = max(origW, origH)
        val scale = if (maxSide > MAX_DET_SIDE_LEN) {
            MAX_DET_SIDE_LEN.toFloat() / maxSide.toFloat()
        } else {
            1.0f
        }

        val scaledW = max(1, (origW * scale).roundToInt())
        val scaledH = max(1, (origH * scale).roundToInt())
        val padW = max(32, ((scaledW + 31) / 32) * 32)
        val padH = max(32, ((scaledH + 31) / 32) * 32)

        val paddedBitmap = Bitmap.createBitmap(padW, padH, Bitmap.Config.ARGB_8888)
        var inputTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val canvas = Canvas(paddedBitmap)
            canvas.drawColor(Color.WHITE)
            val srcRect = Rect(0, 0, origW, origH)
            val dstRect = Rect(0, 0, scaledW, scaledH)
            canvas.drawBitmap(crop, srcRect, dstRect, null)

            val inputBuffer = preprocessForDet(paddedBitmap, padW, padH)
            val inputName = session.inputNames.firstOrNull() ?: "x"
            inputTensor = OnnxTensor.createTensor(
                env,
                inputBuffer,
                longArrayOf(1L, 3L, padH.toLong(), padW.toLong())
            )

            result = session.run(mapOf(inputName to inputTensor))
            val outTensor = result[0] as OnnxTensor
            val shape = outTensor.info.shape
            val outH = if (shape.size >= 4) shape[2].toInt() else padH
            val outW = if (shape.size >= 4) shape[3].toInt() else padW
            val fb = outTensor.floatBuffer
            val probMap = FloatArray(fb.remaining())
            fb.get(probMap)

            val validW = ((scaledW.toFloat() / padW.toFloat()) * outW).roundToInt().coerceIn(1, outW)
            val validH = ((scaledH.toFloat() / padH.toFloat()) * outH).roundToInt().coerceIn(1, outH)

            val rawBoxes = extractBoxesFromProbMap(
                probMap = probMap,
                mapW = outW,
                mapH = outH,
                validW = validW,
                validH = validH,
                origW = origW,
                origH = origH
            )
            val merged = mergeSameLineFragments(rawBoxes)
            return sortLineBoxes(merged)
        } catch (e: Exception) {
            Log.e(TAG, "PP-OCR line detection failed: ${e.message}", e)
            return emptyList()
        } finally {
            try { result?.close() } catch (_: Exception) {}
            try { inputTensor?.close() } catch (_: Exception) {}
            paddedBitmap.recycle()
        }
    }

    private fun preprocessForDet(bitmap: Bitmap, width: Int, height: Int): FloatBuffer {
        val planeSize = width * height
        val pixels = IntArray(planeSize)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val buffer = allocDirectFloatBuffer(3 * planeSize)
        for (i in 0 until planeSize) {
            val px = pixels[i]
            val r = ((px shr 16) and 0xFF) / 255.0f
            val g = ((px shr 8) and 0xFF) / 255.0f
            val b = (px and 0xFF) / 255.0f

            // BGR channel order with ImageNet normalization per PP-OCRv6 inference.yml
            buffer.put(i, (b - DET_MEAN_0) / DET_STD_0)
            buffer.put(planeSize + i, (g - DET_MEAN_1) / DET_STD_1)
            buffer.put(2 * planeSize + i, (r - DET_MEAN_2) / DET_STD_2)
        }
        buffer.rewind()
        return buffer
    }

    private fun extractBoxesFromProbMap(
        probMap: FloatArray,
        mapW: Int,
        mapH: Int,
        validW: Int,
        validH: Int,
        origW: Int,
        origH: Int
    ): List<RectF> {
        val visited = BooleanArray(validW * validH)
        val queue = IntArray(validW * validH)
        val boxes = mutableListOf<RectF>()

        val scaleX = origW.toFloat() / validW.toFloat()
        val scaleY = origH.toFloat() / validH.toFloat()

        for (y in 0 until validH) {
            val rowOffset = y * mapW
            val visitRowOffset = y * validW
            for (x in 0 until validW) {
                val visitIdx = visitRowOffset + x
                if (visited[visitIdx]) continue
                if (probMap[rowOffset + x] < DET_BINARIZE_THRESH) continue

                var head = 0
                var tail = 0
                queue[tail++] = visitIdx
                visited[visitIdx] = true

                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                var pixelCount = 0

                while (head < tail) {
                    val current = queue[head++]
                    val cx = current % validW
                    val cy = current / validW
                    pixelCount++

                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    // 8-connectivity neighbors
                    for (dy in -1..1) {
                        val ny = cy + dy
                        if (ny < 0 || ny >= validH) continue
                        val nRowMap = ny * mapW
                        val nRowVisit = ny * validW
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx
                            if (nx < 0 || nx >= validW) continue
                            val nVisitIdx = nRowVisit + nx
                            if (!visited[nVisitIdx] && probMap[nRowMap + nx] >= DET_BINARIZE_THRESH) {
                                visited[nVisitIdx] = true
                                queue[tail++] = nVisitIdx
                            }
                        }
                    }
                }

                val boxW = maxX - minX + 1
                val boxH = maxY - minY + 1
                if (boxW < DET_MIN_BOX_SIDE || boxH < DET_MIN_BOX_SIDE || pixelCount < DET_MIN_BOX_AREA) {
                    continue
                }

                // Compute mean probability inside the axis-aligned bounding box
                var probSum = 0f
                var areaCount = 0
                for (by in minY..maxY) {
                    val bRow = by * mapW
                    for (bx in minX..maxX) {
                        probSum += probMap[bRow + bx]
                        areaCount++
                    }
                }
                val boxScore = if (areaCount > 0) probSum / areaCount.toFloat() else 0f
                if (boxScore < DET_BOX_THRESH) continue

                // DB unclip expansion: D = (area * unclipRatio) / perimeter
                val area = boxW.toFloat() * boxH.toFloat()
                val perimeter = 2f * (boxW.toFloat() + boxH.toFloat())
                val expand = if (perimeter > 0f) (area * DET_UNCLIP_RATIO) / perimeter else 0f

                val left = ((minX - expand) * scaleX).coerceIn(0f, origW.toFloat())
                val top = ((minY - expand) * scaleY).coerceIn(0f, origH.toFloat())
                val right = ((maxX + 1 + expand) * scaleX).coerceIn(left, origW.toFloat())
                val bottom = ((maxY + 1 + expand) * scaleY).coerceIn(top, origH.toFloat())

                if (right - left >= 4f && bottom - top >= 4f) {
                    boxes.add(RectF(left, top, right, bottom))
                }
            }
        }
        return boxes
    }

    private fun mergeSameLineFragments(initialBoxes: List<RectF>): List<RectF> {
        if (initialBoxes.size <= 1) return initialBoxes
        val boxes = initialBoxes.map { RectF(it) }.toMutableList()
        var merged = true
        while (merged) {
            merged = false
            var i = 0
            while (i < boxes.size) {
                val a = boxes[i]
                var j = i + 1
                while (j < boxes.size) {
                    val b = boxes[j]
                    val aVertical = a.height() > a.width() * VERTICAL_ASPECT_RATIO
                    val bVertical = b.height() > b.width() * VERTICAL_ASPECT_RATIO
                    if (!aVertical && !bVertical && shouldMergeHorizontalLine(a, b)) {
                        a.union(b)
                        boxes.removeAt(j)
                        merged = true
                    } else {
                        j++
                    }
                }
                i++
            }
        }
        return boxes
    }

    private fun shouldMergeHorizontalLine(a: RectF, b: RectF): Boolean {
        val vOverlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        val minH = min(a.height(), b.height())
        if (minH <= 0f || vOverlap <= minH * 0.5f) return false

        val hGap = when {
            a.right < b.left -> b.left - a.right
            b.right < a.left -> a.left - b.right
            else -> 0f
        }
        return hGap <= minH * 0.75f
    }

    private fun sortLineBoxes(boxes: List<RectF>): List<RectF> {
        if (boxes.size <= 1) return boxes
        val verticalCount = boxes.count { it.height() > it.width() * VERTICAL_ASPECT_RATIO }
        val isMostlyVertical = verticalCount > boxes.size / 2

        if (isMostlyVertical) {
            // Vertical manga layout: group into columns right-to-left, top-to-bottom within column
            val byRight = boxes.sortedByDescending { it.centerX() }
            val cols = mutableListOf<MutableList<RectF>>()
            for (box in byRight) {
                val lastCol = cols.lastOrNull()
                if (lastCol == null) {
                    cols.add(mutableListOf(box))
                } else {
                    val colMinLeft = lastCol.minOf { it.left }
                    val colMaxRight = lastCol.maxOf { it.right }
                    val overlapX = min(colMaxRight, box.right) - max(colMinLeft, box.left)
                    val minW = min(colMaxRight - colMinLeft, box.width())
                    if (minW > 0f && overlapX > minW * 0.45f) {
                        lastCol.add(box)
                    } else {
                        cols.add(mutableListOf(box))
                    }
                }
            }
            return cols.flatMap { col -> col.sortedBy { it.top } }
        }

        // Horizontal layout: group into rows top-to-bottom, left-to-right within row
        val byTop = boxes.sortedBy { it.top }
        val rows = mutableListOf<MutableList<RectF>>()
        for (box in byTop) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows.add(mutableListOf(box))
            } else {
                val rowMinTop = lastRow.minOf { it.top }
                val rowMaxBottom = lastRow.maxOf { it.bottom }
                val overlapY = min(rowMaxBottom, box.bottom) - max(rowMinTop, box.top)
                val minH = min(rowMaxBottom - rowMinTop, box.height())
                if (minH > 0f && overlapY > minH * 0.45f) {
                    lastRow.add(box)
                } else {
                    rows.add(mutableListOf(box))
                }
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    private fun cropLine(source: Bitmap, rect: RectF): Bitmap? {
        val left = rect.left.roundToInt().coerceIn(0, source.width - 1)
        val top = rect.top.roundToInt().coerceIn(0, source.height - 1)
        val right = rect.right.roundToInt().coerceIn(left + 1, source.width)
        val bottom = rect.bottom.roundToInt().coerceIn(top + 1, source.height)
        val width = right - left
        val height = bottom - top
        if (width <= 1 || height <= 1) return null
        return Bitmap.createBitmap(source, left, top, width, height)
    }

    private fun recognizeLineBitmap(
        env: OrtEnvironment,
        session: OrtSession,
        dict: List<String>,
        lineBitmap: Bitmap
    ): String {
        if (lineBitmap.width < 2 || lineBitmap.height < 2) return ""

        // Rotate vertical text lines 90 degrees CCW so characters read left-to-right
        val oriented = if (lineBitmap.height > lineBitmap.width * VERTICAL_ASPECT_RATIO) {
            val matrix = Matrix().apply { postRotate(-90f) }
            Bitmap.createBitmap(lineBitmap, 0, 0, lineBitmap.width, lineBitmap.height, matrix, true)
        } else {
            lineBitmap
        }

        val targetW = ceil(REC_HEIGHT.toDouble() * oriented.width.toDouble() / oriented.height.toDouble())
            .toInt()
            .coerceIn(REC_MIN_WIDTH, REC_MAX_WIDTH)

        val resized = if (oriented.width == targetW && oriented.height == REC_HEIGHT) {
            oriented
        } else {
            Bitmap.createScaledBitmap(oriented, targetW, REC_HEIGHT, true)
        }

        var inputTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val inputBuffer = preprocessForRec(resized, targetW, REC_HEIGHT)
            val inputName = session.inputNames.firstOrNull() ?: "x"
            inputTensor = OnnxTensor.createTensor(
                env,
                inputBuffer,
                longArrayOf(1L, 3L, REC_HEIGHT.toLong(), targetW.toLong())
            )

            result = session.run(mapOf(inputName to inputTensor))
            val outTensor = result[0] as OnnxTensor
            val shape = outTensor.info.shape
            if (shape.size < 3) return ""
            val timeSteps = shape[1].toInt()
            val numClasses = shape[2].toInt()
            val fb = outTensor.floatBuffer

            return decodeCtc(fb, timeSteps, numClasses, dict)
        } catch (e: Exception) {
            Log.e(TAG, "PP-OCR line recognition failed: ${e.message}", e)
            return ""
        } finally {
            try { result?.close() } catch (_: Exception) {}
            try { inputTensor?.close() } catch (_: Exception) {}
            if (resized != oriented) {
                resized.recycle()
            }
            if (oriented != lineBitmap) {
                oriented.recycle()
            }
        }
    }

    private fun preprocessForRec(bitmap: Bitmap, width: Int, height: Int): FloatBuffer {
        val planeSize = width * height
        val pixels = IntArray(planeSize)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val buffer = allocDirectFloatBuffer(3 * planeSize)
        for (i in 0 until planeSize) {
            val px = pixels[i]
            val r = ((px shr 16) and 0xFF) / 127.5f - 1.0f
            val g = ((px shr 8) and 0xFF) / 127.5f - 1.0f
            val b = (px and 0xFF) / 127.5f - 1.0f

            // BGR channel order with (pixel/255 - 0.5) / 0.5 normalization
            buffer.put(i, b)
            buffer.put(planeSize + i, g)
            buffer.put(2 * planeSize + i, r)
        }
        buffer.rewind()
        return buffer
    }

    /**
     * Greedy CTC decoding for PP-OCRv6 Small:
     * class 0 = blank, classes 1..dict.size = dictionary[class - 1], class dict.size + 1 = space.
     */
    private fun decodeCtc(
        logits: FloatBuffer,
        timeSteps: Int,
        numClasses: Int,
        dict: List<String>
    ): String {
        val sb = StringBuilder()
        var prevIdx = -1
        for (t in 0 until timeSteps) {
            val rowBase = t * numClasses
            var bestIdx = 0
            var bestVal = Float.NEGATIVE_INFINITY
            for (c in 0 until numClasses) {
                val v = logits.get(rowBase + c)
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
            }
            if (bestIdx != 0 && bestIdx != prevIdx) {
                val charIdx = bestIdx - 1
                if (charIdx in dict.indices) {
                    sb.append(dict[charIdx])
                } else if (charIdx == dict.size) {
                    sb.append(' ')
                }
            }
            prevIdx = bestIdx
        }
        return sb.toString()
    }

    private fun joinRecognizedLines(lines: List<String>): String {
        if (lines.isEmpty()) return ""
        if (lines.size == 1) return lines[0]
        val sb = StringBuilder(lines[0])
        for (i in 1 until lines.size) {
            val prevLast = sb.lastOrNull()
            val nextFirst = lines[i].firstOrNull()
            val joinWithoutSpace = prevLast != null && nextFirst != null &&
                isCjkNoSpaceChar(prevLast) && isCjkNoSpaceChar(nextFirst)
            if (!joinWithoutSpace) {
                sb.append(' ')
            }
            sb.append(lines[i])
        }
        return sb.toString()
    }

    private fun isCjkNoSpaceChar(ch: Char): Boolean {
        return ch in '\u3040'..'\u30FF' || // Hiragana & Katakana
            ch in '\u4E00'..'\u9FFF' ||    // CJK Unified Ideographs
            ch in '\u3400'..'\u4DBF' ||    // CJK Extension A
            ch in '\u3000'..'\u303F'       // CJK Symbols & Punctuation
    }

    private fun allocDirectFloatBuffer(floatCount: Int): FloatBuffer {
        return ByteBuffer
            .allocateDirect(floatCount * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }
}
