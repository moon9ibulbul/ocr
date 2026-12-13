package com.astral.ocr.ocr

enum class LocalOcrModel(
    val id: String,
    val displayName: String,
    val subtitle: String
) {
    HAYAI(
        id = "hayai",
        displayName = "Hayai OCR",
        subtitle = "ONNX lokal • Vision + Decoder + Tokenizer"
    ),
    PPOCR_V6_SMALL(
        id = "ppocr_v6_small",
        displayName = "PP-OCRv6 Small",
        subtitle = "ONNX lokal • Deteksi baris (manga_det) + Rec + Kamus"
    ),
    ML_KIT(
        id = "ml_kit",
        displayName = "ML Kit",
        subtitle = "Google ML Kit on-device • Tertanam di aplikasi"
    );

    companion object {
        fun fromId(id: String?): LocalOcrModel {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: HAYAI
        }
    }
}

enum class MlKitScript(
    val id: String,
    val displayName: String
) {
    KOREAN("korean", "Korea"),
    JAPANESE("japanese", "Jepang"),
    CHINESE("chinese", "Mandarin"),
    LATIN("latin", "Latin");

    companion object {
        fun fromId(id: String?): MlKitScript {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: KOREAN
        }
    }
}
