package com.astral.ocr.data

import android.graphics.Bitmap

const val DEFAULT_SEGMENT_HEIGHT = 1400
const val DEFAULT_SEGMENT_OVERLAP = 80
const val MIN_SEGMENT_HEIGHT = 400

/**
 * Memotong bitmap secara vertikal menjadi beberapa segmen dengan overlap agar teks di batas potongan tidak hilang.
 * Overlap menjaga bubble yang melintasi batas tetap terbaca di segmen berikutnya.
 */
fun sliceVerticalWithOverlap(
    bitmap: Bitmap,
    targetHeight: Int = DEFAULT_SEGMENT_HEIGHT,
    overlap: Int = DEFAULT_SEGMENT_OVERLAP,
): List<Bitmap> {
    if (bitmap.height <= targetHeight) return listOf(bitmap)

    val slices = mutableListOf<Bitmap>()
    var top = 0
    val step = (targetHeight - overlap).coerceAtLeast(1)

    while (top < bitmap.height) {
        val sliceHeight = if (top + targetHeight > bitmap.height) bitmap.height - top else targetHeight
        val slice = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, sliceHeight)
        slices.add(slice)
        top += step
    }
    return slices
}

/**
 * Mengubah ukuran bitmap secara proporsional hanya jika lebar melebihi [maxWidth].
 */
fun resizeMaxWidth(bitmap: Bitmap, maxWidth: Int = 1080): Bitmap {
    if (bitmap.width <= maxWidth || maxWidth <= 0) return bitmap
    val targetHeight = ((bitmap.height.toLong() * maxWidth) / bitmap.width).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, maxWidth, targetHeight, true)
}

/**
 * Memangkas area polos vertikal (misal jeda putih/hitam panjang antar panel) tanpa menyentuh area yang berisi gambar atau teks.
 */
fun trimVerticalBlankSpace(
    bitmap: Bitmap,
    minBlankRun: Int = 160,
    keepMargin: Int = 80,
    tolerance: Int = 8
): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= minBlankRun) return bitmap

    val rowPixels = IntArray(width)

    fun isRowSimilar(rowA: IntArray, refPixel: Int): Boolean {
        val refR = (refPixel shr 16) and 0xFF
        val refG = (refPixel shr 8) and 0xFF
        val refB = refPixel and 0xFF
        for (x in rowA.indices) {
            val p = rowA[x]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            if (kotlin.math.abs(r - refR) > tolerance ||
                kotlin.math.abs(g - refG) > tolerance ||
                kotlin.math.abs(b - refB) > tolerance
            ) {
                return false
            }
        }
        return true
    }

    val keptRanges = mutableListOf<IntRange>()
    var nonBlankStart: Int? = null
    var blankRunStart: Int? = null
    var blankRefPixel = 0

    for (y in 0 until height) {
        bitmap.getPixels(rowPixels, 0, width, 0, y, width, 1)
        val firstPixel = rowPixels[0]
        val rowIsUniform = isRowSimilar(rowPixels, firstPixel)

        val currentBlankStart = blankRunStart
        val matchesActiveBlank = if (currentBlankStart != null && rowIsUniform) {
            isRowSimilar(intArrayOf(firstPixel), blankRefPixel)
        } else {
            false
        }

        if (rowIsUniform) {
            if (currentBlankStart == null) {
                nonBlankStart?.let { start ->
                    if (y > start) keptRanges.add(start until y)
                    nonBlankStart = null
                }
                blankRunStart = y
                blankRefPixel = firstPixel
            } else if (!matchesActiveBlank) {
                val runLen = y - currentBlankStart
                if (runLen > minBlankRun) {
                    val halfKeep = keepMargin / 2
                    keptRanges.add(currentBlankStart until (currentBlankStart + halfKeep))
                    keptRanges.add((y - (keepMargin - halfKeep)) until y)
                } else {
                    keptRanges.add(currentBlankStart until y)
                }
                blankRunStart = y
                blankRefPixel = firstPixel
            }
        } else {
            if (currentBlankStart != null) {
                val runLen = y - currentBlankStart
                if (runLen > minBlankRun) {
                    val halfKeep = keepMargin / 2
                    keptRanges.add(currentBlankStart until (currentBlankStart + halfKeep))
                    keptRanges.add((y - (keepMargin - halfKeep)) until y)
                } else {
                    keptRanges.add(currentBlankStart until y)
                }
                blankRunStart = null
            }
            if (nonBlankStart == null) {
                nonBlankStart = y
            }
        }
    }

    nonBlankStart?.let { start ->
        if (height > start) keptRanges.add(start until height)
    }
    blankRunStart?.let { start ->
        val runLen = height - start
        if (runLen > minBlankRun) {
            val halfKeep = keepMargin / 2
            keptRanges.add(start until (start + halfKeep))
            keptRanges.add((height - (keepMargin - halfKeep)) until height)
        } else {
            keptRanges.add(start until height)
        }
    }

    val totalHeight = keptRanges.sumOf { (it.last - it.first + 1).coerceAtLeast(0) }
    if (totalHeight <= 0 || totalHeight >= height) return bitmap

    val result = Bitmap.createBitmap(width, totalHeight, bitmap.config ?: Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(result)
    var destY = 0
    for (range in keptRanges) {
        val h = range.last - range.first + 1
        if (h <= 0) continue
        val srcRect = android.graphics.Rect(0, range.first, width, range.last + 1)
        val dstRect = android.graphics.Rect(0, destY, width, destY + h)
        canvas.drawBitmap(bitmap, srcRect, dstRect, null)
        destY += h
    }
    return result
}

