package com.astral.ocr.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Text and bubble detector using detector-v4-s_int8.onnx (RT-DETR).
 * Follows AstralTyper's tiling, scaling, NMS, and touching-box merge logic for long webtoon images.
 * No tight-text post-processing is applied; uses the default model bounding boxes directly.
 */
class LocalTextDetector(private val modelManager: LocalModelManager) {

    data class DetectedRegion(
        val rect: RectF,
        val label: Long
    ) {
        val isDialog: Boolean get() = label == LABEL_TEXT_BUBBLE
        val isOutside: Boolean get() = label == LABEL_TEXT_FREE
    }

    private data class Detection(
        val rect: RectF,
        val score: Float,
        val label: Long
    )

    companion object {
        private const val TAG = "LocalTextDetector"
        private const val INPUT_SIZE = 640
        private const val STRIDE = 512
        private const val CONFIDENCE_THRESHOLD = 0.35f
        private const val IOU_THRESHOLD = 0.5f
        private const val MIN_BOX_SIZE = 20f
        private const val TOUCHING_TOLERANCE_PX = 15f
        private const val ALIGNMENT_OVERLAP_RATIO = 0.5f

        const val LABEL_BUBBLE = 0L
        const val LABEL_TEXT_BUBBLE = 1L
        const val LABEL_TEXT_FREE = 2L
    }

    private val sessionLock = Any()
    @Volatile
    private var ortSession: OrtSession? = null

    private fun getSession(): OrtSession {
        ortSession?.let { return it }
        synchronized(sessionLock) {
            ortSession?.let { return it }
            val modelFile = modelManager.detectorModelFile
            require(modelFile.exists() && modelFile.length() > 0L) {
                "Model detektor belum diunduh."
            }
            val env = OrtEnvironment.getEnvironment()
            val sessionOptions = OrtSession.SessionOptions().apply {
                try {
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    val numCores = Runtime.getRuntime().availableProcessors()
                    val optimalThreads = (numCores / 2).coerceIn(1, 4)
                    setInterOpNumThreads(optimalThreads)
                    setIntraOpNumThreads(optimalThreads)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to configure session options", e)
                }
            }
            return env.createSession(modelFile.absolutePath, sessionOptions).also {
                ortSession = it
            }
        }
    }

    fun close() {
        synchronized(sessionLock) {
            try {
                ortSession?.close()
            } catch (_: Exception) {
            } finally {
                ortSession = null
            }
        }
    }

    suspend fun detect(
        bitmap: Bitmap,
        includeDialog: Boolean = true,
        includeOutside: Boolean = true
    ): List<DetectedRegion> = withContext(Dispatchers.Default) {
        val allowedLabels = mutableSetOf<Long>()
        if (includeDialog) allowedLabels.add(LABEL_TEXT_BUBBLE)
        if (includeOutside) allowedLabels.add(LABEL_TEXT_FREE)
        if (allowedLabels.isEmpty()) return@withContext emptyList()

        val originalWidth = bitmap.width
        val originalHeight = bitmap.height
        val targetWidth = INPUT_SIZE

        // Same long-webtoon scaling strategy as AstralTyper:
        // Resize to 640px width if height < 35000; otherwise keep full resolution.
        val scaleFactor = if (originalHeight < 35000 && originalWidth > targetWidth) {
            targetWidth.toFloat() / originalWidth
        } else {
            1.0f
        }

        val procBitmap = if (scaleFactor < 1.0f) {
            val targetHeight = (originalHeight * scaleFactor).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        } else {
            bitmap
        }

        try {
            val width = procBitmap.width
            val height = procBitmap.height

            val session = getSession()
            val env = OrtEnvironment.getEnvironment()

            val inputNames = session.inputNames
            val imageInputName = inputNames.find { it.contains("image", ignoreCase = true) } ?: "images"
            val sizeInputName = inputNames.find {
                it.contains("size", ignoreCase = true) || it.contains("orig", ignoreCase = true)
            } ?: "orig_target_sizes"

            // 1. Calculate sliding-window tile positions (640x640, stride 512)
            val tiles = mutableListOf<Point>()
            var y = 0
            while (y < height) {
                val actualY = if (height >= INPUT_SIZE) {
                    if (y + INPUT_SIZE > height) height - INPUT_SIZE else y
                } else {
                    0
                }

                var x = 0
                while (x < width) {
                    val actualX = if (width >= INPUT_SIZE) {
                        if (x + INPUT_SIZE > width) width - INPUT_SIZE else x
                    } else {
                        0
                    }

                    tiles.add(Point(actualX, actualY))
                    if (actualX + INPUT_SIZE >= width) break
                    x += STRIDE
                }

                if (actualY + INPUT_SIZE >= height) break
                y += STRIDE
            }

            // 2. Bounded parallel inference across tiles
            val concurrencyLimit = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)
            val semaphore = Semaphore(concurrencyLimit)
            val allResults = coroutineScope {
                tiles.map { point ->
                    async {
                        semaphore.withPermit {
                            processTile(
                                sourceBitmap = procBitmap,
                                actualX = point.x,
                                actualY = point.y,
                                totalWidth = width,
                                totalHeight = height,
                                env = env,
                                session = session,
                                imageInputName = imageInputName,
                                sizeInputName = sizeInputName
                            )
                        }
                    }
                }.awaitAll()
            }

            // 3. Flatten, filter to requested text labels, apply NMS
            val filteredDetections = allResults
                .flatten()
                .filter { allowedLabels.contains(it.label) }

            val nmsResults = nonMaximumSuppression(filteredDetections)

            // 4. Merge adjacent boxes of the same label (fixes boxes split across tiles)
            val mergedRegions = mergeTouchingBoxes(nmsResults)

            // 5. Map back to original image coordinates and sort in reading order
            val mapped = mergedRegions.map { region ->
                val rect = RectF(
                    (region.rect.left / scaleFactor).coerceIn(0f, originalWidth.toFloat()),
                    (region.rect.top / scaleFactor).coerceIn(0f, originalHeight.toFloat()),
                    (region.rect.right / scaleFactor).coerceIn(0f, originalWidth.toFloat()),
                    (region.rect.bottom / scaleFactor).coerceIn(0f, originalHeight.toFloat())
                )
                DetectedRegion(rect = rect, label = region.label)
            }.filter { it.rect.width() >= 4f && it.rect.height() >= 4f }

            sortReadingOrder(mapped)
        } finally {
            if (procBitmap != bitmap) {
                procBitmap.recycle()
            }
        }
    }

    private fun processTile(
        sourceBitmap: Bitmap,
        actualX: Int,
        actualY: Int,
        totalWidth: Int,
        totalHeight: Int,
        env: OrtEnvironment,
        session: OrtSession,
        imageInputName: String,
        sizeInputName: String
    ): List<Detection> {
        val tileBitmap = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tileBitmap)

        var imageTensor: OnnxTensor? = null
        var sizeTensor: OnnxTensor? = null
        var result: OrtSession.Result? = null
        try {
            val srcRect = Rect(
                actualX,
                actualY,
                min(actualX + INPUT_SIZE, totalWidth),
                min(actualY + INPUT_SIZE, totalHeight)
            )
            val dstRect = Rect(0, 0, srcRect.width(), srcRect.height())
            canvas.drawBitmap(sourceBitmap, srcRect, dstRect, null)

            val floatBuffer = preProcess(tileBitmap)
            imageTensor = OnnxTensor.createTensor(
                env,
                floatBuffer,
                longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            )

            val sizeBuffer = LongBuffer.allocate(2).apply {
                put(INPUT_SIZE.toLong())
                put(INPUT_SIZE.toLong())
                flip()
            }
            sizeTensor = OnnxTensor.createTensor(env, sizeBuffer, longArrayOf(1, 2))

            result = session.run(
                mapOf(
                    imageInputName to imageTensor,
                    sizeInputName to sizeTensor
                )
            )

            val outputs = mutableListOf<Any>()
            for (entry in result) {
                outputs.add(entry.value.value)
            }

            val tileDetections = parsePredictions(outputs)
            return tileDetections.map { detection ->
                val shiftedRect = RectF(detection.rect).apply {
                    offset(actualX.toFloat(), actualY.toFloat())
                    left = max(0f, left)
                    top = max(0f, top)
                    right = min(totalWidth.toFloat(), right)
                    bottom = min(totalHeight.toFloat(), bottom)
                }
                detection.copy(rect = shiftedRect)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Tile inference failed at ($actualX, $actualY): ${e.message}", e)
            return emptyList()
        } finally {
            try { result?.close() } catch (_: Exception) {}
            try { imageTensor?.close() } catch (_: Exception) {}
            try { sizeTensor?.close() } catch (_: Exception) {}
            tileBitmap.recycle()
        }
    }

    private fun preProcess(bitmap: Bitmap): FloatBuffer {
        val count = 1 * 3 * INPUT_SIZE * INPUT_SIZE
        val byteBuffer = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())
        val floatBuffer = byteBuffer.asFloatBuffer()

        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        val stride = INPUT_SIZE * INPUT_SIZE
        for (i in 0 until stride) {
            val pixel = pixels[i]
            floatBuffer.put(i, ((pixel shr 16) and 0xFF) / 255.0f)
            floatBuffer.put(stride + i, ((pixel shr 8) and 0xFF) / 255.0f)
            floatBuffer.put(2 * stride + i, (pixel and 0xFF) / 255.0f)
        }
        return floatBuffer
    }

    private fun parsePredictions(outputs: List<Any>): List<Detection> {
        var boxes: Array<FloatArray>? = null
        var scores: FloatArray? = null
        var labels: LongArray? = null

        for (output in outputs) {
            if (output is Array<*> && output.isNotEmpty()) {
                val first = output[0]
                if (first is Array<*>) {
                    if (first.isNotEmpty() && first[0] is FloatArray) {
                        @Suppress("UNCHECKED_CAST")
                        val batchData = first as Array<FloatArray>
                        if (batchData.isNotEmpty() && batchData[0].size == 4) {
                            boxes = batchData
                        }
                    }
                } else if (first is FloatArray) {
                    scores = first
                } else if (first is LongArray) {
                    labels = first
                } else if (first is IntArray) {
                    labels = LongArray(first.size) { first[it].toLong() }
                }
            }
        }

        if (boxes == null || scores == null || boxes.size != scores.size) {
            return emptyList()
        }

        val detections = mutableListOf<Detection>()
        for (i in boxes.indices) {
            val score = scores[i]
            if (score > CONFIDENCE_THRESHOLD) {
                val box = boxes[i]
                val label = if (labels != null && i < labels.size) labels[i] else -1L
                detections.add(Detection(RectF(box[0], box[1], box[2], box[3]), score, label))
            }
        }
        return detections
    }

    private fun nonMaximumSuppression(detections: List<Detection>): List<DetectedRegion> {
        val sorted = detections.sortedByDescending {
            it.rect.width() * it.rect.height()
        }.toMutableList()

        val results = mutableListOf<DetectedRegion>()
        while (sorted.isNotEmpty()) {
            val best = sorted.removeAt(0)
            val iterator = sorted.iterator()
            while (iterator.hasNext()) {
                val other = iterator.next()
                val iou = calculateIoU(best.rect, other.rect)
                val ios = calculateIoS(other.rect, best.rect)
                if (iou > IOU_THRESHOLD || ios > 0.85f) {
                    iterator.remove()
                }
            }
            if (best.rect.width() > MIN_BOX_SIZE && best.rect.height() > MIN_BOX_SIZE) {
                results.add(DetectedRegion(RectF(best.rect), best.label))
            }
        }
        return results
    }

    private fun mergeTouchingBoxes(initialRegions: List<DetectedRegion>): List<DetectedRegion> {
        val regions = initialRegions.map { DetectedRegion(RectF(it.rect), it.label) }.toMutableList()
        var merged = true
        while (merged) {
            merged = false
            var i = 0
            while (i < regions.size) {
                val regionA = regions[i]
                var j = i + 1
                while (j < regions.size) {
                    val regionB = regions[j]
                    if (regionA.label == regionB.label && shouldMerge(regionA.rect, regionB.rect)) {
                        regionA.rect.union(regionB.rect)
                        regions.removeAt(j)
                        merged = true
                    } else {
                        j++
                    }
                }
                i++
            }
        }
        return regions
    }

    private fun shouldMerge(a: RectF, b: RectF): Boolean {
        val vertGap = when {
            a.bottom < b.top -> b.top - a.bottom
            b.bottom < a.top -> a.top - b.bottom
            else -> -1f
        }
        val hOverlapLen = min(a.right, b.right) - max(a.left, b.left)
        val minWidth = min(a.width(), b.width())
        val isVertAligned = minWidth > 0f && hOverlapLen > 0f && (hOverlapLen / minWidth > ALIGNMENT_OVERLAP_RATIO)
        if (isVertAligned && vertGap <= TOUCHING_TOLERANCE_PX && vertGap > -TOUCHING_TOLERANCE_PX) {
            return true
        }

        val horzGap = when {
            a.right < b.left -> b.left - a.right
            b.right < a.left -> a.left - b.right
            else -> -1f
        }
        val vOverlapLen = min(a.bottom, b.bottom) - max(a.top, b.top)
        val minHeight = min(a.height(), b.height())
        val isHorzAligned = minHeight > 0f && vOverlapLen > 0f && (vOverlapLen / minHeight > ALIGNMENT_OVERLAP_RATIO)
        if (isHorzAligned && horzGap <= TOUCHING_TOLERANCE_PX && horzGap > -TOUCHING_TOLERANCE_PX) {
            return true
        }

        return false
    }

    private fun calculateIoS(inner: RectF, outer: RectF): Float {
        val left = max(inner.left, outer.left)
        val top = max(inner.top, outer.top)
        val right = min(inner.right, outer.right)
        val bottom = min(inner.bottom, outer.bottom)
        if (right < left || bottom < top) return 0f
        val intersectionArea = (right - left) * (bottom - top)
        val innerArea = inner.width() * inner.height()
        if (innerArea <= 0f) return 0f
        return intersectionArea / innerArea
    }

    private fun calculateIoU(a: RectF, b: RectF): Float {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        if (right < left || bottom < top) return 0f
        val intersection = (right - left) * (bottom - top)
        val union = a.width() * a.height() + b.width() * b.height() - intersection
        if (union <= 0f) return 0f
        return intersection / union
    }

    /**
     * Sorts detected regions top-to-bottom; regions sharing significant vertical overlap
     * are grouped into rows and ordered left-to-right.
     */
    private fun sortReadingOrder(regions: List<DetectedRegion>): List<DetectedRegion> {
        if (regions.size <= 1) return regions
        val byTop = regions.sortedBy { it.rect.top }
        val rows = mutableListOf<MutableList<DetectedRegion>>()

        for (region in byTop) {
            val lastRow = rows.lastOrNull()
            if (lastRow == null) {
                rows.add(mutableListOf(region))
            } else {
                val rowMinTop = lastRow.minOf { it.rect.top }
                val rowMaxBottom = lastRow.maxOf { it.rect.bottom }
                val overlapY = min(rowMaxBottom, region.rect.bottom) - max(rowMinTop, region.rect.top)
                val minH = min(rowMaxBottom - rowMinTop, region.rect.height())
                if (minH > 0f && overlapY > minH * 0.45f) {
                    lastRow.add(region)
                } else {
                    rows.add(mutableListOf(region))
                }
            }
        }

        return rows.flatMap { row -> row.sortedBy { it.rect.left } }
    }
}
