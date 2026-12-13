package com.astral.ocr.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device OCR engine backed by bundled Google ML Kit Text Recognition v2.
 * Supports Latin, Korean, Japanese, and Chinese scripts without requiring external downloads.
 */
class MlKitOcrEngine {

    private val lock = Any()
    private val recognizers = mutableMapOf<MlKitScript, TextRecognizer>()

    private fun getRecognizer(script: MlKitScript): TextRecognizer {
        synchronized(lock) {
            return recognizers.getOrPut(script) {
                when (script) {
                    MlKitScript.LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    MlKitScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                    MlKitScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                    MlKitScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                }
            }
        }
    }

    suspend fun recognize(
        crop: Bitmap,
        script: MlKitScript = MlKitScript.KOREAN
    ): String = withContext(Dispatchers.Default) {
        val recognizer = getRecognizer(script)
        val inputImage = InputImage.fromBitmap(crop, 0)
        val visionText = awaitTask(recognizer.process(inputImage))
        val lines = visionText.textBlocks
            .flatMap { block -> block.lines }
            .map { line -> line.text.trim() }
            .filter { it.isNotEmpty() }

        if (lines.isEmpty()) {
            visionText.text.trim()
        } else {
            lines.joinToString(" ")
        }
    }

    private suspend fun awaitTask(task: com.google.android.gms.tasks.Task<Text>): Text =
        suspendCancellableCoroutine { cont ->
            task.addOnSuccessListener { result ->
                if (cont.isActive) {
                    cont.resume(result)
                }
            }.addOnFailureListener { exception ->
                if (cont.isActive) {
                    cont.resumeWithException(exception)
                }
            }.addOnCanceledListener {
                if (cont.isActive) {
                    cont.cancel()
                }
            }
        }

    fun close() {
        synchronized(lock) {
            recognizers.values.forEach { recognizer ->
                try {
                    recognizer.close()
                } catch (_: Exception) {
                }
            }
            recognizers.clear()
        }
    }
}
