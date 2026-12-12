package com.astral.ocr

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.astral.ocr.data.KoreanSpacingPostProcessor
import com.astral.ocr.data.OcrHistoryItem
import com.astral.ocr.data.OcrResult
import com.astral.ocr.data.SettingsRepository
import com.astral.ocr.data.formatCombinedResults
import com.astral.ocr.ocr.HayaiOcrEngine
import com.astral.ocr.ocr.LocalModelManager
import com.astral.ocr.ocr.LocalModelStatus
import com.astral.ocr.ocr.LocalOcrModel
import com.astral.ocr.ocr.LocalOcrService
import com.astral.ocr.ocr.MlKitScript
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

class MainViewModel(
    private val context: Context,
    private val settingsRepository: SettingsRepository = SettingsRepository(context),
    private val modelManager: LocalModelManager = LocalModelManager(context),
    private val localOcrService: LocalOcrService = LocalOcrService(modelManager),
    private val koreanSpacingPostProcessor: KoreanSpacingPostProcessor = KoreanSpacingPostProcessor(context)
) : ViewModel() {

    data class ModelDownloadState(
        val statuses: List<LocalModelStatus> = emptyList(),
        val allAvailable: Boolean = false,
        val isDownloading: Boolean = false,
        val progress: Float = 0f,
        val statusMessage: String? = null
    )

    private data class DownloadOverlay(
        val isDownloading: Boolean = false,
        val progress: Float = 0f,
        val statusMessage: String? = null,
        val refreshVersion: Long = 0L
    )

    data class UiState(
        val isProcessing: Boolean = false,
        val results: List<OcrResult> = emptyList(),
        val lastSavedPath: String? = null,
        val progressMessage: String? = null,
        val selectedOcrModel: LocalOcrModel = LocalOcrModel.HAYAI,
        val mlKitScript: MlKitScript = MlKitScript.KOREAN,
        val legendDialog: String = "()",
        val legendOutside: String = "''",
        val includeDialog: Boolean = true,
        val includeOutside: Boolean = true,
        val legendOverride: String = "default",
        val panelHeaderFormat: String = "Panel {num}",
        val maxPatches: Int = HayaiOcrEngine.DEFAULT_MAX_PATCHES,
        val ocrHistory: List<OcrHistoryItem> = emptyList(),
        val modelState: ModelDownloadState = ModelDownloadState()
    )

    private val mutableResults = MutableStateFlow<List<OcrResult>>(emptyList())
    private val mutableProcessing = MutableStateFlow(false)
    private val mutableLastSavedPath = MutableStateFlow<String?>(null)
    private val mutableProgress = MutableStateFlow<String?>(null)
    private val mutableDownloadOverlay = MutableStateFlow(DownloadOverlay())

    private var processingJob: Job? = null
    private var downloadJob: Job? = null

    val notifications = MutableSharedFlow<String?>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<UiState> = combine(
        settingsRepository.selectedOcrModel,
        settingsRepository.mlKitScript,
        settingsRepository.legendDialog,
        settingsRepository.legendOutside,
        settingsRepository.includeDialog,
        settingsRepository.includeOutside,
        settingsRepository.legendOverride,
        settingsRepository.panelHeaderFormat,
        settingsRepository.maxPatches,
        settingsRepository.ocrHistory,
        mutableProcessing,
        mutableResults,
        mutableLastSavedPath,
        mutableProgress,
        mutableDownloadOverlay
    ) { values ->
        val selectedOcrModel = values[0] as LocalOcrModel
        val mlKitScript = values[1] as MlKitScript
        val legendDialog = values[2] as String
        val legendOutside = values[3] as String
        val includeDialog = values[4] as Boolean
        val includeOutside = values[5] as Boolean
        val legendOverride = values[6] as String
        val panelHeaderFormat = values[7] as String
        val maxPatches = values[8] as Int
        val ocrHistoryStr = values[9] as String
        val processing = values[10] as Boolean
        val results = values[11] as List<OcrResult>
        val saved = values[12] as String?
        val progress = values[13] as String?
        val downloadOverlay = values[14] as DownloadOverlay

        val historyList = try {
            kotlinx.serialization.json.Json.decodeFromString<List<OcrHistoryItem>>(ocrHistoryStr)
        } catch (_: Exception) {
            emptyList()
        }

        val modelState = buildModelState(selectedOcrModel, downloadOverlay)

        UiState(
            isProcessing = processing,
            results = results,
            lastSavedPath = saved,
            progressMessage = progress,
            selectedOcrModel = selectedOcrModel,
            mlKitScript = mlKitScript,
            legendDialog = if (legendDialog.isBlank()) "()" else legendDialog,
            legendOutside = if (legendOutside.isBlank()) "''" else legendOutside,
            includeDialog = includeDialog,
            includeOutside = includeOutside,
            legendOverride = if (legendOverride.isBlank()) "default" else legendOverride,
            panelHeaderFormat = if (panelHeaderFormat.isBlank()) "Panel {num}" else panelHeaderFormat,
            maxPatches = maxPatches.coerceIn(HayaiOcrEngine.MIN_MAX_PATCHES, HayaiOcrEngine.MAX_MAX_PATCHES),
            ocrHistory = historyList,
            modelState = modelState
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        UiState(modelState = buildModelState(LocalOcrModel.HAYAI, DownloadOverlay()))
    )

    var onImagePickedCallback: ((Uri?) -> Unit)? = null
    var onMultipleImagesPickedCallback: ((List<Uri>) -> Unit)? = null
    var onDocumentCreatedCallback: ((Uri?) -> Unit)? = null

    private fun buildModelState(
        model: LocalOcrModel,
        overlay: DownloadOverlay
    ): ModelDownloadState {
        val statuses = modelManager.getStatuses(model)
        return ModelDownloadState(
            statuses = statuses,
            allAvailable = statuses.all { it.isDownloaded },
            isDownloading = overlay.isDownloading,
            progress = overlay.progress,
            statusMessage = overlay.statusMessage
        )
    }

    private fun updateDownloadOverlay(
        isDownloading: Boolean,
        progress: Float,
        statusMessage: String?
    ) {
        val prev = mutableDownloadOverlay.value
        mutableDownloadOverlay.value = DownloadOverlay(
            isDownloading = isDownloading,
            progress = progress,
            statusMessage = statusMessage,
            refreshVersion = prev.refreshVersion + 1L
        )
    }

    fun refreshModelStatus() {
        val prev = mutableDownloadOverlay.value
        mutableDownloadOverlay.value = prev.copy(refreshVersion = prev.refreshVersion + 1L)
    }

    fun downloadModels(forceRedownload: Boolean = false) {
        if (mutableDownloadOverlay.value.isDownloading) return
        val activeModel = uiState.value.selectedOcrModel
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            if (forceRedownload) {
                localOcrService.close()
            }
            updateDownloadOverlay(
                isDownloading = true,
                progress = 0f,
                statusMessage = "Menyiapkan unduhan model ${activeModel.displayName}..."
            )
            val result = modelManager.downloadMissingModels(
                model = activeModel,
                forceRedownload = forceRedownload
            ) { message, progress ->
                updateDownloadOverlay(
                    isDownloading = true,
                    progress = progress,
                    statusMessage = message
                )
            }
            result.fold(
                onSuccess = {
                    updateDownloadOverlay(
                        isDownloading = false,
                        progress = 1f,
                        statusMessage = null
                    )
                    notifications.emit("Model ${activeModel.displayName} siap digunakan.")
                },
                onFailure = { ex ->
                    updateDownloadOverlay(
                        isDownloading = false,
                        progress = 0f,
                        statusMessage = null
                    )
                    notifyError(ex)
                }
            )
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        updateDownloadOverlay(isDownloading = false, progress = 0f, statusMessage = null)
    }

    fun deleteModels() {
        if (mutableDownloadOverlay.value.isDownloading || mutableProcessing.value) return
        val activeModel = uiState.value.selectedOcrModel
        localOcrService.close()
        modelManager.deleteModels(activeModel)
        updateDownloadOverlay(isDownloading = false, progress = 0f, statusMessage = null)
        viewModelScope.launch {
            notifications.emit("Berkas model untuk ${activeModel.displayName} telah dihapus.")
        }
    }

    fun updateSelectedOcrModel(model: LocalOcrModel) {
        if (mutableDownloadOverlay.value.isDownloading || mutableProcessing.value) return
        viewModelScope.launch { settingsRepository.updateSelectedOcrModel(model) }
    }

    fun updateMlKitScript(script: MlKitScript) {
        viewModelScope.launch { settingsRepository.updateMlKitScript(script) }
    }

    fun updateLegendDialog(value: String) {
        viewModelScope.launch { settingsRepository.updateLegendDialog(value) }
    }

    fun updateLegendOutside(value: String) {
        viewModelScope.launch { settingsRepository.updateLegendOutside(value) }
    }

    fun updateIncludeDialog(value: Boolean) {
        viewModelScope.launch { settingsRepository.updateIncludeDialog(value) }
    }

    fun updateIncludeOutside(value: Boolean) {
        viewModelScope.launch { settingsRepository.updateIncludeOutside(value) }
    }

    fun updateLegendOverride(value: String) {
        viewModelScope.launch { settingsRepository.updateLegendOverride(value) }
    }

    fun updatePanelHeaderFormat(value: String) {
        viewModelScope.launch { settingsRepository.updatePanelHeaderFormat(value) }
    }

    fun updateMaxPatches(value: Int) {
        viewModelScope.launch { settingsRepository.updateMaxPatches(value) }
    }

    fun clearHistory() {
        viewModelScope.launch { settingsRepository.updateOcrHistory("[]") }
    }

    fun addHistoryItem(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            val historyList = uiState.value.ocrHistory.toMutableList()
            val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date())
            val newItem = OcrHistoryItem(
                id = java.util.UUID.randomUUID().toString(),
                timestamp = timestamp,
                text = text
            )
            historyList.add(0, newItem)
            while (historyList.size > 50) {
                historyList.removeAt(historyList.lastIndex)
            }
            val serialized = kotlinx.serialization.json.Json.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(OcrHistoryItem.serializer()),
                historyList
            )
            settingsRepository.updateOcrHistory(serialized)
        }
    }

    fun processSingle(contentResolver: ContentResolver, uri: Uri) {
        processingJob?.cancel()
        processingJob = viewModelScope.launch {
            performProcessing(contentResolver, listOf(uri))
        }
    }

    fun processBulk(contentResolver: ContentResolver, uris: List<Uri>) {
        if (uris.isEmpty()) return
        processingJob?.cancel()
        processingJob = viewModelScope.launch {
            performProcessing(contentResolver, uris)
        }
    }

    fun clearResults() {
        mutableResults.value = emptyList()
    }

    fun cancelProcessing() {
        processingJob?.cancel()
        mutableProcessing.value = false
        mutableProgress.value = null
        processingJob = null
    }

    fun setLastSavedPath(path: String?) {
        mutableLastSavedPath.value = path
    }

    private fun notifyError(ex: Throwable) {
        val message = ex.message ?: "Terjadi kesalahan tidak diketahui"
        viewModelScope.launch {
            notifications.emit(message)
        }
    }

    private suspend fun performProcessing(contentResolver: ContentResolver, uris: List<Uri>) {
        mutableProcessing.value = true
        mutableProgress.value = "Menyiapkan OCR lokal..."
        val newResults = mutableListOf<OcrResult>()
        val total = uris.size

        try {
            val currentState = uiState.value
            val activeModel = currentState.selectedOcrModel

            if (!modelManager.areModelsAvailable(activeModel)) {
                mutableProgress.value = "Mengunduh model ${activeModel.displayName} yang belum tersedia..."
                val dlResult = modelManager.downloadMissingModels(model = activeModel) { message, progress ->
                    mutableProgress.value = message
                    updateDownloadOverlay(
                        isDownloading = true,
                        progress = progress,
                        statusMessage = message
                    )
                }
                updateDownloadOverlay(isDownloading = false, progress = 0f, statusMessage = null)
                if (dlResult.isFailure) {
                    dlResult.exceptionOrNull()?.let { notifyError(it) }
                    return
                }
            }

            for ((index, uri) in uris.withIndex()) {
                coroutineContext.ensureActive()
                val start = System.currentTimeMillis()
                val result = localOcrService.extractText(
                    contentResolver = contentResolver,
                    uri = uri,
                    pageIndex = index,
                    totalPages = total,
                    ocrModel = activeModel,
                    mlKitScript = currentState.mlKitScript,
                    legendDialog = currentState.legendDialog,
                    legendOutside = currentState.legendOutside,
                    includeDialog = currentState.includeDialog,
                    includeOutside = currentState.includeOutside,
                    legendOverride = currentState.legendOverride,
                    maxPatches = currentState.maxPatches,
                    koreanSpacingCorrector = koreanSpacingPostProcessor::correctSpacing,
                    onProgress = { message -> mutableProgress.value = message }
                )
                result.fold(
                    onSuccess = { text ->
                        val duration = System.currentTimeMillis() - start
                        newResults.add(OcrResult(uri.toString(), text, duration))
                    },
                    onFailure = { ex ->
                        notifyError(ex)
                    }
                )
            }
            mutableResults.value = newResults
            if (newResults.isNotEmpty()) {
                val combinedText = formatCombinedResults(context, newResults, uiState.value.panelHeaderFormat)
                addHistoryItem(combinedText)
            }
        } finally {
            mutableProgress.value = null
            mutableProcessing.value = false
            processingJob = null
        }
    }

    override fun onCleared() {
        super.onCleared()
        localOcrService.close()
        koreanSpacingPostProcessor.close()
    }
}

class MainViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MainViewModel(context.applicationContext) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
