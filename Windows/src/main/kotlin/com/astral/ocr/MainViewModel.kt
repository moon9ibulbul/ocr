package com.astral.ocr

import com.astral.ocr.data.DEFAULT_SEGMENT_HEIGHT
import com.astral.ocr.data.KoreanSpacingPostProcessor
import com.astral.ocr.data.MIN_SEGMENT_HEIGHT
import com.astral.ocr.data.OcrResult
import com.astral.ocr.data.SettingsRepository
import com.astral.ocr.network.GeminiOcrService
import kotlinx.coroutines.CoroutineScope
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
import java.io.File
import kotlin.coroutines.coroutineContext

class MainViewModel(
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository = SettingsRepository(),
    private val geminiOcrService: GeminiOcrService = GeminiOcrService(),
    private val koreanSpacingPostProcessor: KoreanSpacingPostProcessor = KoreanSpacingPostProcessor()
) {

    data class SumopodBalanceState(
        val balance: Double? = null,
        val spend: Double? = null,
        val maxBudget: Double? = null,
        val isLoading: Boolean = false,
        val error: String? = null
    )

    data class UiState(
        val apiKey: String = "",
        val model: String = DEFAULT_MODEL,
        val fallbackModel: String = DEFAULT_FALLBACK_MODEL,
        val isProcessing: Boolean = false,
        val results: List<OcrResult> = emptyList(),
        val bulkMode: Boolean = false,
        val lastSavedPath: String? = null,
        val progressMessage: String? = null,
        val apiProvider: String = "gemini",
        val customApiEndpoint: String = "",
        val sumopodBalance: SumopodBalanceState = SumopodBalanceState(),
        val sliceEnabled: Boolean = true,
        val sliceHeight: Int = DEFAULT_SEGMENT_HEIGHT,
        val customLegend: String = "//",
        val legendBubbleRound: String = "()",
        val legendBubbleSquare: String = "[]",
        val legendOutside: String = "''",
        val ocrHistory: List<com.astral.ocr.data.OcrHistoryItem> = emptyList(),
        val batchSize: Int = 1,
        val includeBubbleRound: Boolean = true,
        val includeBubbleSquare: Boolean = true,
        val includeSFX: Boolean = true,
        val includeOutside: Boolean = true,
        val comicMode: String = "manhwa",
        val panelHeaderFormat: String = "Panel {num}",
        val legendOverride: String = "default",
        val koreanSpacingEnabled: Boolean = false,
        val imageCompressionEnabled: Boolean = false,
        val trimBlankSpaceEnabled: Boolean = false,
        val disableThinkingEnabled: Boolean = false
    )

    private val mutableResults = MutableStateFlow<List<OcrResult>>(emptyList())
    private val mutableProcessing = MutableStateFlow(false)
    private val mutableBulkMode = MutableStateFlow(false)
    private val mutableLastSavedPath = MutableStateFlow<String?>(null)
    private val mutableProgress = MutableStateFlow<String?>(null)
    private val mutableSumopodBalance = MutableStateFlow(SumopodBalanceState())

    private var processingJob: Job? = null
    private var balanceJob: Job? = null

    val notifications = MutableSharedFlow<String?>(replay = 0, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    @Suppress("UNCHECKED_CAST")
    val uiState: StateFlow<UiState> = combine(
        settingsRepository.apiKey,
        settingsRepository.model,
        settingsRepository.apiProvider,
        settingsRepository.sliceEnabled,
        settingsRepository.sliceHeight,
        settingsRepository.customLegend,
        settingsRepository.legendBubbleRound,
        settingsRepository.legendBubbleSquare,
        settingsRepository.legendOutside,
        settingsRepository.ocrHistory,
        settingsRepository.batchSize,
        settingsRepository.includeBubbleRound,
        settingsRepository.includeBubbleSquare,
        settingsRepository.includeSFX,
        settingsRepository.includeOutside,
        settingsRepository.comicMode,
        settingsRepository.panelHeaderFormat,
        settingsRepository.legendOverride,
        settingsRepository.fallbackModel,
        settingsRepository.customApiEndpoint,
        settingsRepository.koreanSpacingEnabled,
        settingsRepository.imageCompressionEnabled,
        settingsRepository.trimBlankSpaceEnabled,
        settingsRepository.disableThinkingEnabled,
        mutableProcessing,
        mutableResults,
        mutableBulkMode,
        mutableLastSavedPath,
        mutableProgress,
        mutableSumopodBalance
    ) { values ->
        val apiKey = values[0] as String
        val model = values[1] as String
        val apiProvider = values[2] as String
        val sliceEnabled = values[3] as Boolean
        val sliceHeight = values[4] as Int
        val customLegend = values[5] as String
        val legendBubbleRound = values[6] as String
        val legendBubbleSquare = values[7] as String
        val legendOutside = values[8] as String
        val ocrHistory = values[9] as List<com.astral.ocr.data.OcrHistoryItem>
        val batchSizeVal = values[10] as Int
        val includeBubbleRoundVal = values[11] as Boolean
        val includeBubbleSquareVal = values[12] as Boolean
        val includeSFXVal = values[13] as Boolean
        val includeOutsideVal = values[14] as Boolean
        val comicModeVal = values[15] as String
        val panelHeaderFormatVal = values[16] as String
        val legendOverrideVal = values[17] as String
        val fallbackModelVal = values[18] as String
        val customApiEndpointVal = values[19] as String
        val koreanSpacingEnabledVal = values[20] as Boolean
        val imageCompressionEnabledVal = values[21] as Boolean
        val trimBlankSpaceEnabledVal = values[22] as Boolean
        val disableThinkingEnabledVal = values[23] as Boolean
        val processing = values[24] as Boolean
        val results = values[25] as List<OcrResult>
        val bulk = values[26] as Boolean
        val saved = values[27] as String?
        val progress = values[28] as String?
        val sumopodBalanceVal = values[29] as SumopodBalanceState

        UiState(
            apiKey = apiKey,
            model = if (model.isBlank()) DEFAULT_MODEL else model,
            fallbackModel = if (fallbackModelVal.isBlank()) DEFAULT_FALLBACK_MODEL else fallbackModelVal,
            apiProvider = apiProvider,
            customApiEndpoint = customApiEndpointVal,
            sumopodBalance = sumopodBalanceVal,
            isProcessing = processing,
            results = results,
            bulkMode = bulk,
            lastSavedPath = saved,
            progressMessage = progress,
            sliceEnabled = sliceEnabled,
            sliceHeight = sliceHeight.coerceAtLeast(MIN_SEGMENT_HEIGHT),
            customLegend = if (customLegend.isBlank()) "//" else customLegend,
            legendBubbleRound = if (legendBubbleRound.isBlank()) "()" else legendBubbleRound,
            legendBubbleSquare = if (legendBubbleSquare.isBlank()) "[]" else legendBubbleSquare,
            legendOutside = if (legendOutside.isBlank()) "''" else legendOutside,
            ocrHistory = ocrHistory,
            batchSize = batchSizeVal,
            includeBubbleRound = includeBubbleRoundVal,
            includeBubbleSquare = includeBubbleSquareVal,
            includeSFX = includeSFXVal,
            includeOutside = includeOutsideVal,
            comicMode = comicModeVal,
            panelHeaderFormat = if (panelHeaderFormatVal.isBlank()) "Panel {num}" else panelHeaderFormatVal,
            legendOverride = if (legendOverrideVal.isBlank()) "default" else legendOverrideVal,
            koreanSpacingEnabled = koreanSpacingEnabledVal,
            imageCompressionEnabled = imageCompressionEnabledVal,
            trimBlankSpaceEnabled = trimBlankSpaceEnabledVal,
            disableThinkingEnabled = disableThinkingEnabledVal
        )
    }.stateIn(scope, SharingStarted.Eagerly, UiState())

    fun toggleBulkMode(enabled: Boolean) {
        mutableBulkMode.value = enabled
    }

    fun updateApiKey(value: String) {
        scope.launch {
            settingsRepository.updateApiKey(value)
        }
    }

    fun updateModel(value: String) {
        scope.launch {
            settingsRepository.updateModel(value)
        }
    }

    fun updateFallbackModel(value: String) {
        scope.launch {
            settingsRepository.updateFallbackModel(value)
        }
    }

    fun updateApiProvider(value: String) {
        scope.launch {
            settingsRepository.updateApiProvider(value)
        }
    }

    fun updateCustomApiEndpoint(value: String) {
        scope.launch {
            settingsRepository.updateCustomApiEndpoint(value)
        }
    }

    fun refreshSumopodBalance(apiKeyOverride: String? = null) {
        val key = (apiKeyOverride ?: uiState.value.apiKey).trim()
        if (key.isBlank()) {
            mutableSumopodBalance.value = SumopodBalanceState(error = "Masukkan Sumopod Token untuk melihat balance.")
            return
        }
        balanceJob?.cancel()
        balanceJob = scope.launch {
            mutableSumopodBalance.value = mutableSumopodBalance.value.copy(isLoading = true, error = null)
            val result = geminiOcrService.fetchSumopodBalance(key)
            result.fold(
                onSuccess = { info ->
                    mutableSumopodBalance.value = SumopodBalanceState(
                        balance = info.balance,
                        spend = info.spend,
                        maxBudget = info.maxBudget,
                        isLoading = false,
                        error = null
                    )
                },
                onFailure = { ex ->
                    mutableSumopodBalance.value = mutableSumopodBalance.value.copy(
                        isLoading = false,
                        error = ex.message ?: "Gagal memuat balance."
                    )
                }
            )
        }
    }

    fun updateSliceEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.updateSliceEnabled(enabled)
        }
    }

    fun updateSliceHeight(value: Int) {
        scope.launch {
            val safeValue = value.coerceAtLeast(MIN_SEGMENT_HEIGHT)
            settingsRepository.updateSliceHeight(safeValue)
        }
    }

    fun updateCustomLegend(value: String) {
        scope.launch {
            settingsRepository.updateCustomLegend(value)
        }
    }

    fun updateLegendBubbleRound(value: String) {
        scope.launch {
            settingsRepository.updateLegendBubbleRound(value)
        }
    }

    fun updateLegendBubbleSquare(value: String) {
        scope.launch {
            settingsRepository.updateLegendBubbleSquare(value)
        }
    }

    fun updateLegendOutside(value: String) {
        scope.launch {
            settingsRepository.updateLegendOutside(value)
        }
    }

    fun updateBatchSize(value: Int) {
        scope.launch {
            settingsRepository.updateBatchSize(value)
        }
    }

    fun updateIncludeBubbleRound(value: Boolean) {
        scope.launch {
            settingsRepository.updateIncludeBubbleRound(value)
        }
    }

    fun updateIncludeBubbleSquare(value: Boolean) {
        scope.launch {
            settingsRepository.updateIncludeBubbleSquare(value)
        }
    }

    fun updateIncludeSFX(value: Boolean) {
        scope.launch {
            settingsRepository.updateIncludeSFX(value)
        }
    }

    fun updateIncludeOutside(value: Boolean) {
        scope.launch {
            settingsRepository.updateIncludeOutside(value)
        }
    }

    fun updateComicMode(value: String) {
        scope.launch {
            settingsRepository.updateComicMode(value)
        }
    }

    fun updatePanelHeaderFormat(value: String) {
        scope.launch {
            settingsRepository.updatePanelHeaderFormat(value)
        }
    }

    fun updateLegendOverride(value: String) {
        scope.launch {
            settingsRepository.updateLegendOverride(value)
        }
    }

    fun updateKoreanSpacingEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.updateKoreanSpacingEnabled(enabled)
        }
    }

    fun updateImageCompressionEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.updateImageCompressionEnabled(enabled)
        }
    }

    fun updateTrimBlankSpaceEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.updateTrimBlankSpaceEnabled(enabled)
        }
    }

    fun updateDisableThinkingEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.updateDisableThinkingEnabled(enabled)
        }
    }

    fun clearHistory() {
        scope.launch {
            settingsRepository.updateOcrHistory(emptyList())
        }
    }

    fun addHistoryItem(text: String) {
        if (text.isBlank()) return
        scope.launch {
            val historyList = uiState.value.ocrHistory.toMutableList()
            val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            val newItem = com.astral.ocr.data.OcrHistoryItem(
                id = java.util.UUID.randomUUID().toString(),
                timestamp = timestamp,
                text = text
            )
            historyList.add(0, newItem)
            while (historyList.size > 50) {
                historyList.removeAt(historyList.lastIndex)
            }
            settingsRepository.updateOcrHistory(historyList)
        }
    }

    private val naturalOrderComparator = Comparator<File> { f1, f2 ->
        val s1 = f1.name
        val s2 = f2.name

        val regex = Regex("(\\d+)|(\\D+)")
        val chunks1 = regex.findAll(s1).map { it.value }.toList()
        val chunks2 = regex.findAll(s2).map { it.value }.toList()

        var i = 0
        while (i < chunks1.size && i < chunks2.size) {
            val c1 = chunks1[i]
            val c2 = chunks2[i]

            val isDigit1 = c1[0].isDigit()
            val isDigit2 = c2[0].isDigit()

            val result = if (isDigit1 && isDigit2) {
                val n1 = c1.toBigIntegerOrNull()
                val n2 = c2.toBigIntegerOrNull()
                if (n1 != null && n2 != null) {
                    val cmp = n1.compareTo(n2)
                    if (cmp != 0) cmp else c1.compareTo(c2)
                } else {
                    c1.compareTo(c2)
                }
            } else {
                c1.compareTo(c2, ignoreCase = true)
            }

            if (result != 0) return@Comparator result
            i++
        }
        val lenCmp = chunks1.size.compareTo(chunks2.size)
        if (lenCmp != 0) lenCmp else s1.compareTo(s2)
    }

    fun processSingle(file: File) {
        processingJob?.cancel()
        processingJob = scope.launch {
            performProcessing(listOf(file))
        }
    }

    fun processBulk(files: List<File>) {
        if (files.isEmpty()) return
        processingJob?.cancel()
        processingJob = scope.launch {
            val sortedFiles = files.sortedWith(naturalOrderComparator)
            performProcessing(sortedFiles)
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

    companion object {
        const val DEFAULT_MODEL = "gemini-3.1-flash-lite"
        const val DEFAULT_FALLBACK_MODEL = "gpt-5.6-luna"
    }

    private fun notifyError(ex: Throwable) {
        val message = ex.message ?: "Terjadi kesalahan tidak diketahui"
        scope.launch {
            notifications.emit(message)
        }
    }

    private suspend fun performProcessing(files: List<File>) {
        mutableProcessing.value = true
        mutableProgress.value = "Menyiapkan gambar..."
        val newResults = mutableListOf<OcrResult>()
        val total = files.size

        try {
            for ((index, file) in files.withIndex()) {
                coroutineContext.ensureActive()
                val start = System.currentTimeMillis()
                val result = geminiOcrService.extractSpeech(
                    file,
                    uiState.value.apiKey,
                    uiState.value.model,
                    apiProvider = uiState.value.apiProvider,
                    sliceEnabled = uiState.value.sliceEnabled,
                    targetSliceHeight = uiState.value.sliceHeight,
                    pageIndex = index,
                    totalPages = total,
                    onProgress = { message -> mutableProgress.value = message },
                    customLegend = uiState.value.customLegend,
                    legendBubbleRound = uiState.value.legendBubbleRound,
                    legendBubbleSquare = uiState.value.legendBubbleSquare,
                    legendOutside = uiState.value.legendOutside,
                    batchSize = uiState.value.batchSize,
                    includeBubbleRound = uiState.value.includeBubbleRound,
                    includeBubbleSquare = uiState.value.includeBubbleSquare,
                    includeSFX = uiState.value.includeSFX,
                    includeOutside = uiState.value.includeOutside,
                    comicMode = uiState.value.comicMode,
                    legendOverride = uiState.value.legendOverride,
                    fallbackModel = uiState.value.fallbackModel,
                    customApiEndpoint = uiState.value.customApiEndpoint,
                    koreanSpacingEnabled = uiState.value.koreanSpacingEnabled,
                    koreanSpacingCorrector = koreanSpacingPostProcessor::correctSpacing,
                    imageCompressionEnabled = uiState.value.imageCompressionEnabled,
                    trimBlankSpaceEnabled = uiState.value.trimBlankSpaceEnabled,
                    disableThinkingEnabled = uiState.value.disableThinkingEnabled
                )
                result.fold(
                    onSuccess = { text ->
                        val duration = System.currentTimeMillis() - start
                        newResults.add(OcrResult(file.name, text, duration))
                    },
                    onFailure = { ex ->
                        notifyError(ex)
                    }
                )
            }
            mutableResults.value = newResults
            if (newResults.isNotEmpty()) {
                val combinedText = com.astral.ocr.data.formatCombinedResults(newResults, uiState.value.panelHeaderFormat)
                addHistoryItem(combinedText)
            }
        } finally {
            mutableProgress.value = null
            mutableProcessing.value = false
            processingJob = null
        }
    }
}
