package com.astral.ocr.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.astral.ocr.ocr.HayaiOcrEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.localDataStore by preferencesDataStore(name = "astral_local_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val legendDialog = stringPreferencesKey("legend_dialog")
        val legendOutside = stringPreferencesKey("legend_outside")
        val includeDialog = booleanPreferencesKey("include_dialog")
        val includeOutside = booleanPreferencesKey("include_outside")
        val legendOverride = stringPreferencesKey("legend_override")
        val panelHeaderFormat = stringPreferencesKey("panel_header_format")
        val maxPatches = intPreferencesKey("max_patches")
        val koreanSpacingEnabled = booleanPreferencesKey("korean_spacing_enabled")
        val ocrHistory = stringPreferencesKey("ocr_history")
    }

    val legendDialog: Flow<String> = context.localDataStore.data.map {
        it[Keys.legendDialog].orEmpty().ifBlank { "()" }
    }
    val legendOutside: Flow<String> = context.localDataStore.data.map {
        it[Keys.legendOutside].orEmpty().ifBlank { "''" }
    }
    val includeDialog: Flow<Boolean> = context.localDataStore.data.map {
        it[Keys.includeDialog] ?: true
    }
    val includeOutside: Flow<Boolean> = context.localDataStore.data.map {
        it[Keys.includeOutside] ?: true
    }
    val legendOverride: Flow<String> = context.localDataStore.data.map {
        it[Keys.legendOverride].orEmpty().ifBlank { "default" }
    }
    val panelHeaderFormat: Flow<String> = context.localDataStore.data.map {
        it[Keys.panelHeaderFormat].orEmpty().ifBlank { "Panel {num}" }
    }
    val maxPatches: Flow<Int> = context.localDataStore.data.map {
        (it[Keys.maxPatches] ?: HayaiOcrEngine.DEFAULT_MAX_PATCHES)
            .coerceIn(HayaiOcrEngine.MIN_MAX_PATCHES, HayaiOcrEngine.MAX_MAX_PATCHES)
    }
    val koreanSpacingEnabled: Flow<Boolean> = context.localDataStore.data.map {
        it[Keys.koreanSpacingEnabled] ?: true
    }
    val ocrHistory: Flow<String> = context.localDataStore.data.map {
        it[Keys.ocrHistory].orEmpty().ifBlank { "[]" }
    }

    suspend fun updateLegendDialog(value: String) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.legendDialog] = value
        }
    }

    suspend fun updateLegendOutside(value: String) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.legendOutside] = value
        }
    }

    suspend fun updateIncludeDialog(value: Boolean) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.includeDialog] = value
        }
    }

    suspend fun updateIncludeOutside(value: Boolean) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.includeOutside] = value
        }
    }

    suspend fun updateLegendOverride(value: String) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.legendOverride] = value
        }
    }

    suspend fun updatePanelHeaderFormat(value: String) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.panelHeaderFormat] = value
        }
    }

    suspend fun updateMaxPatches(value: Int) {
        val safeValue = value.coerceIn(HayaiOcrEngine.MIN_MAX_PATCHES, HayaiOcrEngine.MAX_MAX_PATCHES)
        context.localDataStore.edit { prefs ->
            prefs[Keys.maxPatches] = safeValue
        }
    }

    suspend fun updateKoreanSpacingEnabled(enabled: Boolean) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.koreanSpacingEnabled] = enabled
        }
    }

    suspend fun updateOcrHistory(value: String) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.ocrHistory] = value
        }
    }
}
