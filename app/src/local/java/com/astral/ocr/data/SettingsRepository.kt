package com.astral.ocr.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.astral.ocr.ocr.HayaiOcrEngine
import com.astral.ocr.ocr.LocalOcrModel
import com.astral.ocr.ocr.MlKitScript
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.localDataStore by preferencesDataStore(name = "astral_local_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val selectedOcrModel = stringPreferencesKey("selected_ocr_model")
        val mlKitScript = stringPreferencesKey("ml_kit_script")
        val legendDialog = stringPreferencesKey("legend_dialog")
        val legendOutside = stringPreferencesKey("legend_outside")
        val includeDialog = booleanPreferencesKey("include_dialog")
        val includeOutside = booleanPreferencesKey("include_outside")
        val legendOverride = stringPreferencesKey("legend_override")
        val panelHeaderFormat = stringPreferencesKey("panel_header_format")
        val maxPatches = intPreferencesKey("max_patches")
        val ocrHistory = stringPreferencesKey("ocr_history")
    }

    val selectedOcrModel: Flow<LocalOcrModel> = context.localDataStore.data.map {
        LocalOcrModel.fromId(it[Keys.selectedOcrModel])
    }
    val mlKitScript: Flow<MlKitScript> = context.localDataStore.data.map {
        MlKitScript.fromId(it[Keys.mlKitScript])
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
    val ocrHistory: Flow<String> = context.localDataStore.data.map {
        it[Keys.ocrHistory].orEmpty().ifBlank { "[]" }
    }

    suspend fun updateSelectedOcrModel(model: LocalOcrModel) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.selectedOcrModel] = model.id
        }
    }

    suspend fun updateMlKitScript(script: MlKitScript) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.mlKitScript] = script.id
        }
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

    suspend fun updateOcrHistory(value: String) {
        context.localDataStore.edit { prefs ->
            prefs[Keys.ocrHistory] = value
        }
    }
}
