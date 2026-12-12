package com.astral.ocr.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.astral.ocr.MainViewModel
import com.astral.ocr.data.OcrResult
import com.astral.ocr.data.formatCombinedResults
import com.astral.ocr.ocr.LocalOcrModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: MainViewModel.UiState,
    paddingValues: PaddingValues,
    onPickMultiple: () -> Unit,
    onDownloadModels: () -> Unit,
    onCancelDownload: () -> Unit,
    onClear: () -> Unit,
    onSaveResult: (String, String) -> Unit,
    onCancelProcessing: () -> Unit
) {
    val activeModelLabel = if (uiState.selectedOcrModel == LocalOcrModel.ML_KIT) {
        "${uiState.selectedOcrModel.displayName} (${uiState.mlKitScript.displayName})"
    } else {
        uiState.selectedOcrModel.displayName
    }

    val missingModelDescription = when (uiState.selectedOcrModel) {
        LocalOcrModel.HAYAI ->
            "Unduh model Detector (v4-s INT8) dan Hayai OCR (Vision, Decoder, Tokenizer) agar OCR dapat berjalan 100% offline."
        LocalOcrModel.PPOCR_V6_SMALL ->
            "Unduh model Detector (v4-s INT8) dan PP-OCRv6 Small (manga_det, manga_rec, kamus) agar OCR dapat berjalan 100% offline."
        LocalOcrModel.ML_KIT ->
            "Unduh model Detector (v4-s INT8) untuk deteksi area teks. Model OCR ML Kit sudah tertanam offline di aplikasi."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!uiState.modelState.allAvailable || uiState.modelState.isDownloading) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (uiState.modelState.isDownloading) {
                            "Mengunduh Model ${uiState.selectedOcrModel.displayName}..."
                        } else {
                            "Model ${uiState.selectedOcrModel.displayName} Belum Lengkap"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (uiState.modelState.isDownloading) {
                        Text(
                            text = uiState.modelState.statusMessage ?: "Mengunduh...",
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
                        Text(
                            text = missingModelDescription,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = onDownloadModels,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !uiState.isProcessing
                        ) {
                            Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Unduh Model")
                        }
                    }
                }
            }
        }

        Text(
            text = "Model aktif: $activeModelLabel",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onPickMultiple,
            modifier = Modifier.fillMaxWidth(),
            enabled = !uiState.isProcessing && !uiState.modelState.isDownloading
        ) {
            Icon(
                imageVector = Icons.Default.Image,
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Pilih Gambar")
        }

        if (uiState.isProcessing) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(12.dp))
                Text(uiState.progressMessage ?: "Memproses OCR lokal...")
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onCancelProcessing) {
                    Text("Batal")
                }
            }
        }

        if (uiState.results.isNotEmpty()) {
            ActionRow(
                onClear = onClear,
                onSaveResult = onSaveResult,
                panelHeaderFormat = uiState.panelHeaderFormat,
                results = uiState.results
            )
            ResultList(results = uiState.results)
        }
    }
}

@Composable
private fun ActionRow(
    onClear: () -> Unit,
    onSaveResult: (String, String) -> Unit,
    panelHeaderFormat: String,
    results: List<OcrResult>
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val combinedText = remember(results, panelHeaderFormat) {
        formatCombinedResults(context, results, panelHeaderFormat)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AssistChip(
            onClick = {
                clipboard.setText(AnnotatedString(combinedText))
            },
            label = { Text("Salin Semua") },
            leadingIcon = {
                Icon(imageVector = Icons.Default.ContentCopy, contentDescription = null)
            }
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClear) {
                Icon(imageVector = Icons.Default.DeleteSweep, contentDescription = "Bersihkan")
            }
            IconButton(
                onClick = {
                    val filename = "astral_local_result.txt"
                    onSaveResult(filename, combinedText)
                }
            ) {
                Icon(imageVector = Icons.Default.FileDownload, contentDescription = "Simpan")
            }
        }
    }
}

@Composable
private fun ResultList(results: List<OcrResult>) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(results) { result ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(imageVector = Icons.Default.ListAlt, contentDescription = null)
                        Text(text = "Gambar", fontWeight = FontWeight.SemiBold)
                        Text(text = result.imageUri, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(text = result.processedText, style = MaterialTheme.typography.bodyLarge)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Durasi: ${result.durationMillis} ms",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
