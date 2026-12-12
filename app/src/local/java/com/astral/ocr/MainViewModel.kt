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
import com.astral.ocr.ocr.LocalOcrService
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

    data class UiState(
        val isProcessing: Boolean = false,
        val results: List<OcrResult> = emptyList(),
        val lastSavedPath: String? = null,
        val progressMessage: String? = null,
        val legendDialog: String = "()",
        val legendOutside: String = "''",
        val includeDialog: Boolean = true,
        val includeOutside: Boolean = true,
        val legendOverride: String = "default",
        val panelHeaderFormat: String = "Panel {num}",
        val maxPatches: Int = HayaiOcrEngine.DEFAULT_MAX_PATCHES,
        val koreanSpacingEnabled: Boolean = true,
        val ocrHistory: List<OcrHistoryItem> = emptyList(),
        val modelState: ModelDownloadState = ModelDownloadState()
    )

    private val mutableResults = MutableStateFlow<List<OcrResult>>(emptyList())
    private val mutableProcessing = MutableStateFlow(false)
    private val mutableLastSavedPath = MutableStateFlow<String?>(null)
    private val mutableProgress = MutableStateFlow<String?>(null)
    private val mutableModelState = MutableStateFlow(readModelState())

    private var processingJob: Job? = null
    private var downloadJob: Job? = null

    val notifications = MutableSharedFlow<String?>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<UiState> = combine(
        settingsRepository.legendDialog,
        settingsRepository.legendOutside,
        settingsRepository.includeDialog,
        settingsRepository.includeOutside,
        settingsRepository.legendOverride,
        settingsRepository.panelHeaderFormat,
        settingsRepository.maxPatches,
        settingsRepository.koreanSpacingEnabled,
        settingsRepository.ocrHistory,
        mutableProcessing,
        mutableResults,
        mutableLastSavedPath,
        mutableProgress,
        mutableModelState
    ) { values ->
        val legendDialog = values[0] as String
        val legendOutside = values[1] as String
        val includeDialog = values[2] as Boolean
        val includeOutside = values[3] as Boolean
        val legendOverride = values[4] as String
        val panelHeaderFormat = values[5] as String
        val maxPatches = values[6] as Int
        val koreanSpacingEnabled = values[7] as Boolean
        val ocrHistoryStr = values[8] as String
        val processing = values[9] as Boolean
        val results = values[10] as List<OcrResult>
        val saved = values[11] as String?
        val progress = values[12] as String?
        val modelState = values[13] as ModelDownloadState

        val historyList = try {
            kotlinx.serialization.json.Json.decodeFromString<List<OcrHistoryItem>>(ocrHistoryStr)
        } catch (_: Exception) {
            emptyList()
        }

        UiState(
            isProcessing = processing,
            results = results,
            lastSavedPath = saved,
            progressMessage = progress,
            legendDialog = if (legendDialog.isBlank()) "()" else legendDialog,
            legendOutside = if (legendOutside.isBlank()) "''" else legendOutside,
            includeDialog = includeDialog,
            includeOutside = includeOutside,
            legendOverride = if (legendOverride.isBlank()) "default" else legendOverride,
            panelHeaderFormat = if (panelHeaderFormat.isBlank()) "Panel {num}" else panelHeaderFormat,
            maxPatches = maxPatches.coerceIn(HayaiOcrEngine.MIN_MAX_PATCHES, HayaiOcrEngine.MAX_MAX_PATCHES),
            koreanSpacingEnabled = koreanSpacingEnabled,
            ocrHistory = historyList,
            modelState = modelState
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, UiState(modelState = readModelState()))

    var onImagePickedCallback: ((Uri?) -> Unit)? = null
    var onMultipleImagesPickedCallback: ((List<Uri>) -> Unit)? = null
    var onDocumentCreatedCallback: ((Uri?) -> Unit)? = null

    private fun readModelState(
        isDownloading: Boolean = false,
        progress: Float = 0f,
        statusMessage: String? = null
    ): ModelDownloadState {
        val statuses = modelManager.getStatuses()
        return ModelDownloadState(
            statuses = statuses,
            allAvailable = statuses.all { it.isDownloaded },
            isDownloading = isDownloading,
            progress = progress,
            statusMessage = statusMessage
        )
    }

    fun refreshModelStatus() {
        mutableModelState.value = readModelState(
            isDownloading = mutableModelState.value.isDownloading,
            progress = mutableModelState.value.progress,
            statusMessage = mutableModelState.value.statusMessage
        )
    }

    fun downloadModels(forceRedownload: Boolean = false) {
        if (mutableModelState.value.isDownloading) return
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            if (forceRedownload) {
                localOcrService.close()
            }
            mutableModelState.value = readModelState(
                isDownloading = true,
                progress = 0f,
                statusMessage = "Menyiapkan unduhan model..."
            )
            val result = modelManager.downloadMissingModels(forceRedownload = forceRedownload) { message, progress ->
                mutableModelState.value = readModelState(
                    isDownloading = true,
                    progress = progress,
                    statusMessage = message
                )
            }
            result.fold(
                onSuccess = {
                    mutableModelState.value = readModelState(
                        isDownloading = false,
                        progress = 1f,
                        statusMessage = null
                    )
                    notifications.emit("Semua model lokal siap digunakan.")
                },
                onFailure = { ex ->
                    mutableModelState.value = readModelState(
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
        mutableModelState.value = readModelState(isDownloading = false, progress = 0f, statusMessage = null)
    }

    fun deleteModels() {
        if (mutableModelState.value.isDownloading || mutableProcessing.value) return
        localOcrService.close()
        modelManager.deleteAllModels()
        mutableModelState.value = readModelState(isDownloading = false, progress = 0f, statusMessage = null)
        viewModelScope.launch {
            notifications.emit("Model lokal telah dihapus.")
        }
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

    fun updateKoreanSpacingEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateKoreanSpacingEnabled(enabled) }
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
            if (!modelManager.areAllModelsAvailable()) {
                mutableProgress.value = "Mengunduh model lokal yang belum tersedia..."
                val dlResult = modelManager.downloadMissingModels { message, progress ->
                    mutableProgress.value = message
                    mutableModelState.value = readModelState(
                        isDownloading = true,
                        progress = progress,
                        statusMessage = message
                    )
                }
                mutableModelState.value = readModelState(isDownloading = false, progress = 0f, statusMessage = null)
                if (dlResult.isFailure) {
                    dlResult.exceptionOrNull()?.let { notifyError(it) }
                    return
                }
            }

            val currentState = uiState.value
            for ((index, uri) in uris.withIndex()) {
                coroutineContext.ensureActive()
                val start = System.currentTimeMillis()
                val result = localOcrService.extractText(
                    contentResolver = contentResolver,
                    uri = uri,
                    pageIndex = index,
                    totalPages = total,
                    legendDialog = currentState.legendDialog,
                    legendOutside = currentState.legendOutside,
                    includeDialog = currentState.includeDialog,
                    includeOutside = currentState.includeOutside,
                    legendOverride = currentState.legendOverride,
                    maxPatches = currentState.maxPatches,
                    koreanSpacingEnabled = currentState.koreanSpacingEnabled,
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
