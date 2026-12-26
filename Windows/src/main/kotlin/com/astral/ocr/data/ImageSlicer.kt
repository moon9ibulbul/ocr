package com.astral.ocr.data

import java.awt.image.BufferedImage

const val DEFAULT_SEGMENT_HEIGHT = 1400
const val DEFAULT_SEGMENT_OVERLAP = 80
const val MIN_SEGMENT_HEIGHT = 400

/**
 * Memotong BufferedImage secara vertikal menjadi beberapa segmen dengan overlap agar teks di batas potongan tidak hilang.
 * Overlap menjaga bubble yang melintasi batas tetap terbaca di segmen berikutnya.
 */
fun sliceVerticalWithOverlap(
    image: BufferedImage,
    targetHeight: Int = DEFAULT_SEGMENT_HEIGHT,
    overlap: Int = DEFAULT_SEGMENT_OVERLAP,
): List<BufferedImage> {
    if (image.height <= targetHeight) return listOf(image)

    val slices = mutableListOf<BufferedImage>()
    var top = 0
    val step = (targetHeight - overlap).coerceAtLeast(1)

    while (top < image.height) {
        val sliceHeight = if (top + targetHeight > image.height) image.height - top else targetHeight
        val slice = image.getSubimage(0, top, image.width, sliceHeight)
        slices.add(slice)
        top += step
    }
    return slices
}

/**
 * Mengubah ukuran BufferedImage secara proporsional hanya jika lebar melebihi [maxWidth].
 */
fun resizeMaxWidth(image: BufferedImage, maxWidth: Int = 1080): BufferedImage {
    if (image.width <= maxWidth || maxWidth <= 0) return image
    val targetHeight = ((image.height.toLong() * maxWidth) / image.width).toInt().coerceAtLeast(1)
    val imageType = if (image.type != BufferedImage.TYPE_CUSTOM && image.type != 0) image.type else BufferedImage.TYPE_INT_RGB
    val scaled = BufferedImage(maxWidth, targetHeight, imageType)
    val g = scaled.createGraphics()
    try {
        g.setRenderingHint(
            java.awt.RenderingHints.KEY_INTERPOLATION,
            java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR
        )
        g.drawImage(image, 0, 0, maxWidth, targetHeight, null)
    } finally {
        g.dispose()
    }
    return scaled
}

/**
 * Memangkas area polos vertikal (misal jeda putih/hitam panjang antar panel) tanpa menyentuh area yang berisi gambar atau teks.
 */
fun trimVerticalBlankSpace(
    image: BufferedImage,
    minBlankRun: Int = 160,
    keepMargin: Int = 80,
    tolerance: Int = 8
): BufferedImage {
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= minBlankRun) return image

    val rowPixels = IntArray(width)

    fun isPixelSimilar(p1: Int, p2: Int): Boolean {
        val r1 = (p1 shr 16) and 0xFF
        val g1 = (p1 shr 8) and 0xFF
        val b1 = p1 and 0xFF
        val r2 = (p2 shr 16) and 0xFF
        val g2 = (p2 shr 8) and 0xFF
        val b2 = p2 and 0xFF
        return kotlin.math.abs(r1 - r2) <= tolerance &&
            kotlin.math.abs(g1 - g2) <= tolerance &&
            kotlin.math.abs(b1 - b2) <= tolerance
    }

    fun isRowUniform(row: IntArray, refPixel: Int): Boolean {
        for (x in row.indices) {
            if (!isPixelSimilar(row[x], refPixel)) return false
        }
        return true
    }

    val keptRanges = mutableListOf<IntRange>()
    var nonBlankStart: Int? = null
    var blankRunStart: Int? = null
    var blankRefPixel = 0

    for (y in 0 until height) {
        image.getRGB(0, y, width, 1, rowPixels, 0, width)
        val firstPixel = rowPixels[0]
        val rowUniform = isRowUniform(rowPixels, firstPixel)

        val currentBlankStart = blankRunStart
        val matchesActiveBlank = currentBlankStart != null && rowUniform && isPixelSimilar(firstPixel, blankRefPixel)

        if (rowUniform) {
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
    if (totalHeight <= 0 || totalHeight >= height) return image

    val imageType = if (image.type != BufferedImage.TYPE_CUSTOM && image.type != 0) image.type else BufferedImage.TYPE_INT_RGB
    val result = BufferedImage(width, totalHeight, imageType)
    val g = result.createGraphics()
    try {
        var destY = 0
        for (range in keptRanges) {
            val h = range.last - range.first + 1
            if (h <= 0) continue
            g.drawImage(image, 0, destY, width, destY + h, 0, range.first, width, range.last + 1, null)
            destY += h
        }
    } finally {
        g.dispose()
    }
    return result
}

