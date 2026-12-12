package com.astral.ocr.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.astral.ocr.MainViewModel
import com.astral.ocr.ocr.HayaiOcrEngine
import com.astral.ocr.ocr.LocalOcrModel
import com.astral.ocr.ocr.MlKitScript
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: MainViewModel.UiState,
    paddingValues: PaddingValues,
    onBack: () -> Unit,
    onSelectedOcrModelChanged: (LocalOcrModel) -> Unit,
    onMlKitScriptChanged: (MlKitScript) -> Unit,
    onLegendDialogChanged: (String) -> Unit,
    onLegendOutsideChanged: (String) -> Unit,
    onIncludeDialogChanged: (Boolean) -> Unit,
    onIncludeOutsideChanged: (Boolean) -> Unit,
    onLegendOverrideChanged: (String) -> Unit,
    onPanelHeaderFormatChanged: (String) -> Unit,
    onMaxPatchesChanged: (Int) -> Unit,
    onDownloadModels: (Boolean) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModels: () -> Unit,
    onClearHistory: () -> Unit,
    onSaveHistoryItem: (String, String) -> Unit
) {
    val legendDialogState = remember(uiState.legendDialog) { mutableStateOf(uiState.legendDialog) }
    val legendOutsideState = remember(uiState.legendOutside) { mutableStateOf(uiState.legendOutside) }
    val includeDialogState = remember(uiState.includeDialog) { mutableStateOf(uiState.includeDialog) }
    val includeOutsideState = remember(uiState.includeOutside) { mutableStateOf(uiState.includeOutside) }
    val legendOverrideState = remember(uiState.legendOverride) { mutableStateOf(uiState.legendOverride) }
    val panelHeaderFormatState = remember(uiState.panelHeaderFormat) { mutableStateOf(uiState.panelHeaderFormat) }
    val maxPatchesState = remember(uiState.maxPatches) { mutableStateOf(uiState.maxPatches.toString()) }
    val mlKitScriptState = remember(uiState.mlKitScript) { mutableStateOf(uiState.mlKitScript) }

    val canSwitchModel = !uiState.isProcessing && !uiState.modelState.isDownloading

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TopAppBar(
            title = { Text("Pengaturan", style = MaterialTheme.typography.titleLarge) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                }
            }
        )

        // 1. MODEL OCR LOKAL CARD (OVERHAULED FOR MULTI-MODEL SELECTION)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Model OCR Lokal",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "Pilih Engine OCR:",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LocalOcrModel.entries.forEach { model ->
                        val isSelected = uiState.selectedOcrModel == model
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = canSwitchModel) {
                                    onSelectedOcrModelChanged(model)
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        if (canSwitchModel) {
                                            onSelectedOcrModelChanged(model)
                                        }
                                    },
                                    enabled = canSwitchModel
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = model.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = model.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // Model-specific configuration section
                when (uiState.selectedOcrModel) {
                    LocalOcrModel.HAYAI -> {
                        OutlinedTextField(
                            value = maxPatchesState.value,
                            onValueChange = { input ->
                                maxPatchesState.value = input.filter { it.isDigit() }
                            },
                            label = { Text("Maks Patch (Hayai OCR)") },
                            placeholder = { Text(HayaiOcrEngine.DEFAULT_MAX_PATCHES.toString()) },
                            supportingText = {
                                Text("Default: ${HayaiOcrEngine.DEFAULT_MAX_PATCHES} (rentang ${HayaiOcrEngine.MIN_MAX_PATCHES}–${HayaiOcrEngine.MAX_MAX_PATCHES}). Nilai lebih besar meningkatkan ketajaman teks kecil namun lebih lambat.")
                            },
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                    }

                    LocalOcrModel.PPOCR_V6_SMALL -> {
                        Text(
                            text = "Alur kerja: Detector v4-s INT8 mendeteksi bubble/area teks, lalu manga_det memecah per baris, dibaca oleh PP-OCRv6 Small, dan disatukan kembali.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    LocalOcrModel.ML_KIT -> {
                        Text(
                            text = "Bahasa / Aksara ML Kit:",
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MlKitScript.entries.chunked(2).forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEach { script ->
                                        Button(
                                            onClick = { mlKitScriptState.value = script },
                                            modifier = Modifier.weight(1f),
                                            colors = if (mlKitScriptState.value == script) {
                                                ButtonDefaults.buttonColors()
                                            } else {
                                                ButtonDefaults.filledTonalButtonColors()
                                            }
                                        ) {
                                            Text(script.displayName)
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = "Model OCR ML Kit sudah tertanam offline di aplikasi. Hanya membutuhkan Detector v4-s INT8 untuk deteksi bubble/area teks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Berkas Model (${uiState.selectedOcrModel.displayName}):",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )

                uiState.modelState.statuses.forEach { status ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = status.spec.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (status.isDownloaded) {
                                formatFileSize(status.sizeBytes)
                            } else {
                                "Belum diunduh"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.isDownloaded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (uiState.selectedOcrModel == LocalOcrModel.ML_KIT) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Google ML Kit Text Recognition",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Tertanam (Siap)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (uiState.modelState.isDownloading) {
                    Text(
                        text = uiState.modelState.statusMessage ?: "Mengunduh model...",
                        style = MaterialTheme.typography.bodySmall
                    )
                    LinearProgressIndicator(
                        progress = { uiState.modelState.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Batal Unduh")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onDownloadModels(uiState.modelState.allAvailable) },
                            modifier = Modifier.weight(1f),
                            enabled = !uiState.isProcessing
                        ) {
                            Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (uiState.modelState.allAvailable) "Unduh Ulang" else "Unduh Model")
                        }
                        if (uiState.modelState.statuses.any { it.isDownloaded }) {
                            OutlinedButton(
                                onClick = onDeleteModels,
                                enabled = !uiState.isProcessing
                            ) {
                                Icon(imageVector = Icons.Default.Delete, contentDescription = "Hapus Model")
                            }
                        }
                    }
                }
            }
        }

        // 2. FORMAT AWALAN PANEL CARD
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Label,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Format Awalan Panel",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = panelHeaderFormatState.value,
                    onValueChange = { panelHeaderFormatState.value = it },
                    label = { Text("Format Awalan Output") },
                    placeholder = { Text("Panel {num}") },
                    supportingText = {
                        Text("Variabel: {num} (nomor), {name} (nama file), {ext} (ekstensi), {path} (path lengkap)")
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
        }

        // 3. LEGENDA OUTPUT CARD (SIMPLIFIED: DIALOG & TEKS DILUAR BUBBLE + OVERRIDE)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Label,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Legenda Output",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "Override Legenda:",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("default" to "Bawaan", "none" to "Tanpa Legenda").forEach { (id, label) ->
                            Button(
                                onClick = { legendOverrideState.value = id },
                                modifier = Modifier.weight(1f),
                                colors = if (legendOverrideState.value == id) {
                                    ButtonDefaults.buttonColors()
                                } else {
                                    ButtonDefaults.filledTonalButtonColors()
                                }
                            ) {
                                Text(label)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("strip" to "Garis Strip", "number" to "Urutan Angka").forEach { (id, label) ->
                            Button(
                                onClick = { legendOverrideState.value = id },
                                modifier = Modifier.weight(1f),
                                colors = if (legendOverrideState.value == id) {
                                    ButtonDefaults.buttonColors()
                                } else {
                                    ButtonDefaults.filledTonalButtonColors()
                                }
                            ) {
                                Text(label)
                            }
                        }
                    }
                }

                Text(
                    text = "Sertakan di Output:",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodyMedium
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Checkbox(
                            checked = includeDialogState.value,
                            onCheckedChange = { includeDialogState.value = it }
                        )
                        Text("Dialog", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Checkbox(
                            checked = includeOutsideState.value,
                            onCheckedChange = { includeOutsideState.value = it }
                        )
                        Text("Teks Diluar Bubble", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = legendDialogState.value,
                        onValueChange = { legendDialogState.value = it },
                        label = { Text("Legenda Dialog") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = legendOutsideState.value,
                        onValueChange = { legendOutsideState.value = it },
                        label = { Text("Teks Diluar Bubble") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
            }
        }

        Button(
            onClick = {
                val parsedMaxPatches = maxPatchesState.value.toIntOrNull()
                    ?.coerceIn(HayaiOcrEngine.MIN_MAX_PATCHES, HayaiOcrEngine.MAX_MAX_PATCHES)
                    ?: HayaiOcrEngine.DEFAULT_MAX_PATCHES
                onMaxPatchesChanged(parsedMaxPatches)
                onMlKitScriptChanged(mlKitScriptState.value)
                onLegendDialogChanged(legendDialogState.value)
                onLegendOutsideChanged(legendOutsideState.value)
                onIncludeDialogChanged(includeDialogState.value)
                onIncludeOutsideChanged(includeOutsideState.value)
                onLegendOverrideChanged(legendOverrideState.value)
                onPanelHeaderFormatChanged(panelHeaderFormatState.value)
                onBack()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Simpan Pengaturan")
        }

        // 4. RIWAYAT OCR SECTION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Riwayat OCR",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    if (uiState.ocrHistory.isNotEmpty()) {
                        IconButton(onClick = onClearHistory) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Hapus Riwayat",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                if (uiState.ocrHistory.isEmpty()) {
                    Text(
                        text = "Belum ada riwayat pemrosesan.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                } else {
                    uiState.ocrHistory.forEach { historyItem ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = historyItem.timestamp,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = historyItem.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    val sanitizedDate = historyItem.timestamp.replace(" ", "_").replace(":", "-")
                                    val filename = "ocr_local_history_$sanitizedDate.txt"
                                    onSaveHistoryItem(filename, historyItem.text)
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.FileDownload,
                                        contentDescription = "Unduh Ulang",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = bytes / 1024.0
        String.format(Locale.US, "%.1f KB", kb)
    }
}
