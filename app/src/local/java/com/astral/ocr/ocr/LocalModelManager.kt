package com.astral.ocr.ocr

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class LocalModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String
)

data class LocalModelStatus(
    val spec: LocalModelSpec,
    val isDownloaded: Boolean,
    val sizeBytes: Long
)

class LocalModelManager(private val context: Context) {

    companion object {
        private const val TAG = "LocalModelManager"
        private const val MODELS_DIR = "local_ocr_models"
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val USER_AGENT = "AstralOCR-Local/1.0"

        val DETECTOR_SPEC = LocalModelSpec(
            id = "detector",
            displayName = "Text & Bubble Detector (v4-s INT8)",
            fileName = "detector-v4-s_int8.onnx",
            url = "https://huggingface.co/ogkalu/comic-text-and-bubble-detector/resolve/main/detector-v4-s_int8.onnx"
        )

        val VISION_SPEC = LocalModelSpec(
            id = "vision",
            displayName = "Hayai OCR Vision",
            fileName = "hayai-ocr-vision.onnx",
            url = "https://huggingface.co/bulbulmoon/lama/resolve/main/hayai-ocr-vision.onnx"
        )

        val DECODER_SPEC = LocalModelSpec(
            id = "decoder",
            displayName = "Hayai OCR Decoder",
            fileName = "hayai-ocr-decoder.onnx",
            url = "https://huggingface.co/bulbulmoon/lama/resolve/main/hayai-ocr-decoder.onnx"
        )

        val TOKENIZER_SPEC = LocalModelSpec(
            id = "tokenizer",
            displayName = "Hayai OCR Tokenizer",
            fileName = "hayai-ocr-tokenizer.json",
            url = "https://huggingface.co/bulbulmoon/lama/resolve/main/hayai-ocr-tokenizer.json"
        )

        val ALL_SPECS = listOf(
            DETECTOR_SPEC,
            VISION_SPEC,
            DECODER_SPEC,
            TOKENIZER_SPEC
        )
    }

    private val modelsDir: File
        get() = File(context.filesDir, MODELS_DIR)

    fun getFile(spec: LocalModelSpec): File = File(modelsDir, spec.fileName)

    val detectorModelFile: File get() = getFile(DETECTOR_SPEC)
    val visionModelFile: File get() = getFile(VISION_SPEC)
    val decoderModelFile: File get() = getFile(DECODER_SPEC)
    val tokenizerFile: File get() = getFile(TOKENIZER_SPEC)

    fun isModelAvailable(spec: LocalModelSpec): Boolean {
        val f = getFile(spec)
        return f.exists() && f.length() > 0L
    }

    fun areAllModelsAvailable(): Boolean = ALL_SPECS.all { isModelAvailable(it) }

    fun getStatuses(): List<LocalModelStatus> = ALL_SPECS.map { spec ->
        val file = getFile(spec)
        val available = file.exists() && file.length() > 0L
        LocalModelStatus(
            spec = spec,
            isDownloaded = available,
            sizeBytes = if (available) file.length() else 0L
        )
    }

    suspend fun downloadMissingModels(
        forceRedownload: Boolean = false,
        onProgress: (message: String, overallProgress: Float) -> Unit = { _, _ -> }
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val toDownload = if (forceRedownload) {
            ALL_SPECS
        } else {
            ALL_SPECS.filterNot { isModelAvailable(it) }
        }
        if (toDownload.isEmpty()) {
            onProgress("Semua model siap digunakan.", 1f)
            return@withContext Result.success(Unit)
        }

        val totalModels = toDownload.size
        for ((index, spec) in toDownload.withIndex()) {
            currentCoroutineContext().ensureActive()
            val targetFile = getFile(spec)
            val result = downloadFile(
                urlStrInput = spec.url,
                destination = targetFile,
                onProgress = { fileProgress ->
                    val overall = (index + fileProgress.coerceIn(0f, 1f)) / totalModels.toFloat()
                    val pct = (fileProgress * 100f).toInt().coerceIn(0, 100)
                    onProgress("Mengunduh ${spec.displayName} ($pct%)...", overall)
                }
            )
            if (result.isFailure) {
                return@withContext result
            }
        }
        onProgress("Semua model berhasil diunduh.", 1f)
        Result.success(Unit)
    }

    fun deleteAllModels() {
        ALL_SPECS.forEach { spec ->
            val file = getFile(spec)
            if (file.exists()) {
                file.delete()
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            if (tmp.exists()) {
                tmp.delete()
            }
        }
    }

    private suspend fun downloadFile(
        urlStrInput: String,
        destination: File,
        onProgress: (Float) -> Unit
    ): Result<Unit> {
        var connection: HttpURLConnection? = null
        val tmpFile = File(destination.parentFile, "${destination.name}.tmp")
        try {
            destination.parentFile?.mkdirs()

            var currentUrl = urlStrInput
            var redirects = 0
            val maxRedirects = 10

            while (true) {
                currentCoroutineContext().ensureActive()
                val url = URL(currentUrl)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("User-Agent", USER_AGENT)
                    connect()
                }

                val responseCode = connection.responseCode
                if (responseCode in listOf(301, 302, 303, 307, 308)) {
                    if (redirects >= maxRedirects) {
                        return Result.failure(IllegalStateException("Terlalu banyak redirect saat mengunduh ${destination.name}."))
                    }
                    val location = connection.getHeaderField("Location")
                        ?: return Result.failure(IllegalStateException("Redirect tanpa header Location untuk ${destination.name}."))
                    currentUrl = URI(currentUrl).resolve(location).toString()
                    redirects++
                    connection.disconnect()
                    continue
                } else if (responseCode == HttpURLConnection.HTTP_OK) {
                    break
                } else {
                    return Result.failure(IllegalStateException("Gagal mengunduh ${destination.name} (HTTP $responseCode)."))
                }
            }

            val activeConnection = connection
                ?: return Result.failure(IllegalStateException("Koneksi unduhan tidak tersedia untuk ${destination.name}."))

            val fileLength = activeConnection.contentLengthLong
            BufferedInputStream(activeConnection.inputStream).use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var totalRead = 0L
                    var readCount: Int
                    var lastReportedPct = -1
                    while (input.read(buffer).also { readCount = it } != -1) {
                        currentCoroutineContext().ensureActive()
                        output.write(buffer, 0, readCount)
                        totalRead += readCount
                        if (fileLength > 0L) {
                            val progress = totalRead.toFloat() / fileLength.toFloat()
                            val pct = (progress * 100f).toInt()
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(progress)
                            }
                        }
                    }
                    output.flush()
                }
            }
            activeConnection.disconnect()

            if (destination.exists()) {
                destination.delete()
            }
            if (!tmpFile.renameTo(destination)) {
                tmpFile.copyTo(destination, overwrite = true)
                tmpFile.delete()
            }
            onProgress(1f)
            return Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Download failed for ${destination.name}: ${e.message}", e)
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
            return Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }
}
