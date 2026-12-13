package com.astral.ocr.ocr

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import com.astral.ocr.data.KoreanSpacingPostProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt

class LocalOcrService(
    private val modelManager: LocalModelManager,
    private val detector: LocalTextDetector = LocalTextDetector(modelManager),
    private val hayaiEngine: HayaiOcrEngine = HayaiOcrEngine(modelManager),
    private val ppOcrEngine: PpOcrV6Engine = PpOcrV6Engine(modelManager),
    private val mlKitEngine: MlKitOcrEngine = MlKitOcrEngine()
) {

    companion object {
        private const val CROP_MARGIN_PX = 4
    }

    suspend fun extractText(
        contentResolver: ContentResolver,
        uri: Uri,
        pageIndex: Int = 0,
        totalPages: Int = 1,
        ocrModel: LocalOcrModel = LocalOcrModel.HAYAI,
        mlKitScript: MlKitScript = MlKitScript.KOREAN,
        legendDialog: String = "()",
        legendOutside: String = "''",
        includeDialog: Boolean = true,
        includeOutside: Boolean = true,
        legendOverride: String = "default",
        maxPatches: Int = HayaiOcrEngine.DEFAULT_MAX_PATCHES,
        koreanSpacingCorrector: ((String, List<String>) -> String)? = null,
        onProgress: (String) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!modelManager.areModelsAvailable(ocrModel)) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Model untuk ${ocrModel.displayName} belum lengkap. Unduh model terlebih dahulu di halaman utama atau Pengaturan."
                )
            )
        }

        val imageBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return@withContext Result.failure(IOException("Gagal membaca berkas gambar."))

        val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
            ?: return@withContext Result.failure(IOException("Gagal memuat bitmap gambar."))

        try {
            currentCoroutineContext().ensureActive()
            onProgress("Gambar ${pageIndex + 1}/$totalPages: Mendeteksi area teks...")
            val regions = detector.detect(
                bitmap = bitmap,
                includeDialog = includeDialog,
                includeOutside = includeOutside
            )

            if (regions.isEmpty()) {
                return@withContext Result.success("")
            }

            val rawLines = mutableListOf<String>()
            val totalRegions = regions.size
            for ((idx, region) in regions.withIndex()) {
                currentCoroutineContext().ensureActive()
                onProgress("Gambar ${pageIndex + 1}/$totalPages: OCR (${ocrModel.displayName}) ${idx + 1}/$totalRegions...")
                val crop = cropRegion(bitmap, region.rect) ?: continue
                val recognized = try {
                    when (ocrModel) {
                        LocalOcrModel.HAYAI -> hayaiEngine.recognize(crop, maxPatches = maxPatches)
                        LocalOcrModel.PPOCR_V6_SMALL -> ppOcrEngine.recognize(crop)
                        LocalOcrModel.ML_KIT -> mlKitEngine.recognize(crop, script = mlKitScript)
                    }
                } finally {
                    if (crop != bitmap) {
                        crop.recycle()
                    }
                }

                val cleaned = recognized
                    .replace("\r\n", "\n")
                    .split('\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                    .trim()

                if (cleaned.isNotEmpty()) {
                    val legend = if (region.isDialog) legendDialog else legendOutside
                    rawLines.add("$legend : $cleaned")
                }
            }

            val combined = rawLines.joinToString("\n")
            val legendPrefixes = listOf(legendDialog, legendOutside)
            val withOverride = applyLegendOverride(combined, legendOverride, legendPrefixes)

            val finalResult = if (
                koreanSpacingCorrector != null &&
                withOverride.isNotBlank() &&
                KoreanSpacingPostProcessor.containsHangul(withOverride)
            ) {
                onProgress("Gambar ${pageIndex + 1}/$totalPages: Memperbaiki spasi Korea (Kiwi)...")
                koreanSpacingCorrector(withOverride, legendPrefixes)
            } else {
                withOverride
            }

            Result.success(finalResult)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            bitmap.recycle()
        }
    }

    private fun cropRegion(source: Bitmap, rect: RectF): Bitmap? {
        val left = (rect.left.roundToInt() - CROP_MARGIN_PX).coerceIn(0, source.width - 1)
        val top = (rect.top.roundToInt() - CROP_MARGIN_PX).coerceIn(0, source.height - 1)
        val right = (rect.right.roundToInt() + CROP_MARGIN_PX).coerceIn(left + 1, source.width)
        val bottom = (rect.bottom.roundToInt() + CROP_MARGIN_PX).coerceIn(top + 1, source.height)
        val width = right - left
        val height = bottom - top
        if (width <= 1 || height <= 1) return null
        return Bitmap.createBitmap(source, left, top, width, height)
    }

    private fun applyLegendOverride(
        text: String,
        legendOverride: String,
        prefixes: List<String>
    ): String {
        if (text.isBlank()) return text
        if (legendOverride.equals("default", ignoreCase = true)) return text

        val lines = text.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        fun stripPrefix(line: String): String {
            val prefix = prefixes.firstOrNull { candidate ->
                candidate.isNotBlank() && (line.startsWith(candidate) || line.startsWith("$candidate :"))
            }
            return if (prefix != null) {
                line.removePrefix(prefix).trim().removePrefix(":").trim()
            } else {
                line
            }
        }

        return lines.mapIndexed { index, line ->
            val stripped = stripPrefix(line)
            when (legendOverride.lowercase()) {
                "none", "tanpa legenda", "tanpa_legenda" -> stripped
                "strip", "garis strip", "garis_strip" -> "- $stripped"
                "number", "urutan angka", "urutan_angka" -> "${index + 1}. $stripped"
                else -> line
            }
        }.joinToString(separator = "\n")
    }

    fun close() {
        detector.close()
        hayaiEngine.close()
        ppOcrEngine.close()
        mlKitEngine.close()
    }
}
