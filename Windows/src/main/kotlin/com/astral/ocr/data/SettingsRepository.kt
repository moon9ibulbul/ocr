package com.astral.ocr.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SettingsData(
    val apiKey: String = "",
    val model: String = "gemini-3.1-flash-lite",
    val apiProvider: String = "gemini",
    val sliceEnabled: Boolean = true,
    val sliceHeight: Int = 1400,
    val customLegend: String = "//",
    val legendBubbleRound: String = "()",
    val legendBubbleSquare: String = "[]",
    val legendOutside: String = "''",
    val ocrHistory: List<OcrHistoryItem> = emptyList(),
    val batchSize: Int = 1,
    val includeBubbleRound: Boolean = true,
    val includeBubbleSquare: Boolean = true,
    val includeSFX: Boolean = true,
    val includeOutside: Boolean = true,
    val comicMode: String = "manhwa",
    val panelHeaderFormat: String = "Panel {num}",
    val legendOverride: String = "default",
    val fallbackModel: String = "gpt-5.6-luna",
    val customApiEndpoint: String = "",
    val koreanSpacingEnabled: Boolean = false,
    val imageCompressionEnabled: Boolean = false,
    val trimBlankSpaceEnabled: Boolean = false,
    val disableThinkingEnabled: Boolean = false
)

class SettingsRepository {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val settingsFile = File(System.getProperty("user.home") + File.separator + ".astralocr", "settings.json")

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<SettingsData> = _settings.asStateFlow()

    val apiKey: Flow<String> = _settings.map { it.apiKey }
    val model: Flow<String> = _settings.map { it.model }
    val apiProvider: Flow<String> = _settings.map { it.apiProvider }
    val customApiEndpoint: Flow<String> = _settings.map { it.customApiEndpoint }
    val sliceEnabled: Flow<Boolean> = _settings.map { it.sliceEnabled }
    val sliceHeight: Flow<Int> = _settings.map { it.sliceHeight }
    val customLegend: Flow<String> = _settings.map { it.customLegend }
    val legendBubbleRound: Flow<String> = _settings.map { it.legendBubbleRound }
    val legendBubbleSquare: Flow<String> = _settings.map { it.legendBubbleSquare }
    val legendOutside: Flow<String> = _settings.map { it.legendOutside }
    val ocrHistory: Flow<List<OcrHistoryItem>> = _settings.map { it.ocrHistory }
    val batchSize: Flow<Int> = _settings.map { it.batchSize }
    val includeBubbleRound: Flow<Boolean> = _settings.map { it.includeBubbleRound }
    val includeBubbleSquare: Flow<Boolean> = _settings.map { it.includeBubbleSquare }
    val includeSFX: Flow<Boolean> = _settings.map { it.includeSFX }
    val includeOutside: Flow<Boolean> = _settings.map { it.includeOutside }
    val comicMode: Flow<String> = _settings.map { it.comicMode }
    val panelHeaderFormat: Flow<String> = _settings.map { it.panelHeaderFormat }
    val legendOverride: Flow<String> = _settings.map { it.legendOverride }
    val fallbackModel: Flow<String> = _settings.map { it.fallbackModel }
    val koreanSpacingEnabled: Flow<Boolean> = _settings.map { it.koreanSpacingEnabled }
    val imageCompressionEnabled: Flow<Boolean> = _settings.map { it.imageCompressionEnabled }
    val trimBlankSpaceEnabled: Flow<Boolean> = _settings.map { it.trimBlankSpaceEnabled }
    val disableThinkingEnabled: Flow<Boolean> = _settings.map { it.disableThinkingEnabled }

    private fun loadSettings(): SettingsData {
        return try {
            if (settingsFile.exists()) {
                val content = settingsFile.readText()
                json.decodeFromString<SettingsData>(content)
            } else {
                SettingsData()
            }
        } catch (e: Exception) {
            SettingsData()
        }
    }

    private fun saveSettings(data: SettingsData) {
        try {
            settingsFile.parentFile?.mkdirs()
            settingsFile.writeText(json.encodeToString(SettingsData.serializer(), data))
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun updateApiKey(value: String) {
        val newSettings = _settings.value.copy(apiKey = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateFallbackModel(value: String) {
        val newSettings = _settings.value.copy(fallbackModel = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateModel(value: String) {
        val newSettings = _settings.value.copy(model = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateApiProvider(value: String) {
        val newSettings = _settings.value.copy(apiProvider = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateCustomApiEndpoint(value: String) {
        val newSettings = _settings.value.copy(customApiEndpoint = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateSliceEnabled(enabled: Boolean) {
        val newSettings = _settings.value.copy(sliceEnabled = enabled)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateSliceHeight(value: Int) {
        val newSettings = _settings.value.copy(sliceHeight = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateCustomLegend(value: String) {
        val newSettings = _settings.value.copy(customLegend = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateLegendBubbleRound(value: String) {
        val newSettings = _settings.value.copy(legendBubbleRound = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateLegendBubbleSquare(value: String) {
        val newSettings = _settings.value.copy(legendBubbleSquare = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateLegendOutside(value: String) {
        val newSettings = _settings.value.copy(legendOutside = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateOcrHistory(value: List<OcrHistoryItem>) {
        val newSettings = _settings.value.copy(ocrHistory = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateBatchSize(value: Int) {
        val newSettings = _settings.value.copy(batchSize = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateIncludeBubbleRound(value: Boolean) {
        val newSettings = _settings.value.copy(includeBubbleRound = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateIncludeBubbleSquare(value: Boolean) {
        val newSettings = _settings.value.copy(includeBubbleSquare = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateIncludeSFX(value: Boolean) {
        val newSettings = _settings.value.copy(includeSFX = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateIncludeOutside(value: Boolean) {
        val newSettings = _settings.value.copy(includeOutside = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateComicMode(value: String) {
        val newSettings = _settings.value.copy(comicMode = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updatePanelHeaderFormat(value: String) {
        val newSettings = _settings.value.copy(panelHeaderFormat = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateLegendOverride(value: String) {
        val newSettings = _settings.value.copy(legendOverride = value)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateKoreanSpacingEnabled(enabled: Boolean) {
        val newSettings = _settings.value.copy(koreanSpacingEnabled = enabled)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateImageCompressionEnabled(enabled: Boolean) {
        val newSettings = _settings.value.copy(imageCompressionEnabled = enabled)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateTrimBlankSpaceEnabled(enabled: Boolean) {
        val newSettings = _settings.value.copy(trimBlankSpaceEnabled = enabled)
        _settings.value = newSettings
        saveSettings(newSettings)
    }

    suspend fun updateDisableThinkingEnabled(enabled: Boolean) {
        val newSettings = _settings.value.copy(disableThinkingEnabled = enabled)
        _settings.value = newSettings
        saveSettings(newSettings)
    }
}
