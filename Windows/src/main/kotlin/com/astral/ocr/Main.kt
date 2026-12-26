package com.astral.ocr

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.astral.ocr.data.OcrResult
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// Color Scheme matching AstralOCR theme
val MidnightBlue = Color(0xFF0B0B26)
val CosmicPurple = Color(0xFF8A2BE2)
val StellarPink = Color(0xFFFF007F)
val AuroraCyan = Color(0xFF00F0FF)

private val DarkColorScheme = darkColorScheme(
    primary = AuroraCyan,
    secondary = StellarPink,
    tertiary = CosmicPurple,
    background = MidnightBlue,
    surface = Color(0xFF14143C)
)

fun Modifier.gradientBackground(): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                MidnightBlue,
                CosmicPurple,
                StellarPink.copy(alpha = 0.8f)
            )
        ),
        size = size
    )
}

enum class Screen {
    Home, Settings
}

fun main() = application {
    val windowState = rememberWindowState(width = 1150.dp, height = 800.dp)
    Window(
        onCloseRequest = ::exitApplication,
        title = "AstralOCR - Windows Desktop",
        icon = painterResource("icon.png"),
        state = windowState
    ) {
        val scope = rememberCoroutineScope()
        val viewModel = remember { MainViewModel(scope) }
        val uiState by viewModel.uiState.collectAsState()
        var currentScreen by remember { mutableStateOf(Screen.Home) }

        // Alert message state
        var notificationText by remember { mutableStateOf<String?>(null) }
        var showSavedNotification by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            viewModel.notifications.collectLatest { message ->
                message?.let {
                    notificationText = it
                }
            }
        }

        LaunchedEffect(uiState.lastSavedPath) {
            uiState.lastSavedPath?.let {
                showSavedNotification = true
                viewModel.setLastSavedPath(null)
            }
        }

        MaterialTheme(colorScheme = DarkColorScheme) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Box(modifier = Modifier.fillMaxSize().gradientBackground()) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        // SIDEBAR NAVIGATION
                        Sidebar(
                            currentScreen = currentScreen,
                            onScreenSelected = { currentScreen = it }
                        )

                        VerticalDivider(
                            color = Color.White.copy(alpha = 0.1f),
                            thickness = 1.dp
                        )

                        // MAIN CONTENT
                        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                            when (currentScreen) {
                                Screen.Home -> HomeScreen(
                                    uiState = uiState,
                                    viewModel = viewModel
                                )
                                Screen.Settings -> SettingsScreen(
                                    uiState = uiState,
                                    viewModel = viewModel
                                )
                            }
                        }
                    }

                    // Dialog Notification / Snackbar
                    notificationText?.let { text ->
                        AlertDialog(
                            onDismissRequest = { notificationText = null },
                            title = { Text("Error") },
                            text = { Text(text) },
                            confirmButton = {
                                TextButton(onClick = { notificationText = null }) {
                                    Text("OK")
                                }
                            }
                        )
                    }

                    if (showSavedNotification) {
                        AlertDialog(
                            onDismissRequest = { showSavedNotification = false },
                            title = { Text("Berhasil") },
                            text = { Text("Hasil berhasil disimpan ke dalam berkas teks.") },
                            confirmButton = {
                                TextButton(onClick = { showSavedNotification = false }) {
                                    Text("OK")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun Sidebar(
    currentScreen: Screen,
    onScreenSelected: (Screen) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(240.dp)
            .background(MidnightBlue.copy(alpha = 0.7f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // App Header
        Row(
            modifier = Modifier.padding(vertical = 16.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource("icon.png"),
                contentDescription = "AstralOCR",
                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(6.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "AstralOCR",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Navigation Items
        SidebarItem(
            label = "Beranda",
            icon = Icons.Default.Home,
            selected = currentScreen == Screen.Home,
            onClick = { onScreenSelected(Screen.Home) }
        )

        SidebarItem(
            label = "Pengaturan",
            icon = Icons.Default.Settings,
            selected = currentScreen == Screen.Settings,
            onClick = { onScreenSelected(Screen.Settings) }
        )
    }
}

@Composable
fun SidebarItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val background = if (selected) CosmicPurple.copy(alpha = 0.3f) else Color.Transparent
    val tint = if (selected) AuroraCyan else Color.White.copy(alpha = 0.7f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background, shape = RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.7f),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

@Composable
fun HomeScreen(
    uiState: MainViewModel.UiState,
    viewModel: MainViewModel
) {
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current

    Row(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        // LEFT COLUMN: CONTROLS & PICKERS
        Card(
            modifier = Modifier.fillMaxHeight().width(350.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Panel Kontrol",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = AuroraCyan
                )

                Text(
                    text = "Ekstrak bubble speech, SFX, dan teks luar dengan sekali sentuh.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.7f)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Single / Bulk selection Mode
                Text(
                    text = "Mode Pemrosesan:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val bulkOptions = listOf("Single Image", "Bulk Images")
                    bulkOptions.forEachIndexed { index, label ->
                        val isSelected = (index == 1) == uiState.bulkMode
                        OutlinedButton(
                            onClick = { viewModel.toggleBulkMode(index == 1) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) CosmicPurple.copy(alpha = 0.4f) else Color.Transparent,
                                contentColor = if (isSelected) Color.White else Color.White.copy(alpha = 0.6f)
                            ),
                            border = ButtonDefaults.outlinedButtonBorder.copy(
                                brush = Brush.linearGradient(
                                    colors = if (isSelected) listOf(AuroraCyan, StellarPink) else listOf(Color.White.copy(alpha = 0.2f), Color.White.copy(alpha = 0.2f))
                                )
                            )
                        ) {
                            Text(text = label)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Action File Pick Button
                Button(
                    onClick = {
                        if (uiState.bulkMode) {
                            val selectedFiles = pickMultipleFiles()
                            if (selectedFiles.isNotEmpty()) {
                                viewModel.processBulk(selectedFiles)
                            }
                        } else {
                            val selectedFile = pickSingleFile()
                            if (selectedFile != null) {
                                viewModel.processSingle(selectedFile)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !uiState.isProcessing,
                    colors = ButtonDefaults.buttonColors(containerColor = CosmicPurple)
                ) {
                    Icon(
                        imageVector = if (uiState.bulkMode) Icons.Default.LibraryAdd else Icons.Default.Image,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = if (uiState.bulkMode) "Pilih Banyak Gambar" else "Pilih Gambar")
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Processing status indicator
                if (uiState.isProcessing) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = AuroraCyan)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = uiState.progressMessage ?: "Memproses dengan AI...",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { viewModel.cancelProcessing() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Batal")
                        }
                    }
                }
            }
        }

        // RIGHT COLUMN: RESULTS PANE
        Column(
            modifier = Modifier.fillMaxSize().weight(1.0f),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Results Top Toolbar Actions
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.7f)),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Hasil OCR (${uiState.results.size} gambar)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )

                    if (uiState.results.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val combinedText = remember(uiState.results, uiState.panelHeaderFormat) {
                                com.astral.ocr.data.formatCombinedResults(uiState.results, uiState.panelHeaderFormat)
                            }

                            Button(
                                onClick = {
                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(combinedText))
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salin Semua")
                            }

                            Button(
                                onClick = {
                                    val filename = if (uiState.bulkMode) "astral_bulk_result.txt" else "astral_result.txt"
                                    val saveFile = saveFileDialog(defaultFilename = filename)
                                    if (saveFile != null) {
                                        val finalFile = if (saveFile.name.lowercase().endsWith(".txt")) {
                                            saveFile
                                        } else {
                                            File(saveFile.parent, saveFile.name + ".txt")
                                        }
                                        try {
                                            finalFile.writeText(combinedText)
                                            viewModel.setLastSavedPath(finalFile.absolutePath)
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CosmicPurple)
                            ) {
                                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Simpan")
                            }

                            IconButton(onClick = { viewModel.clearResults() }) {
                                Icon(Icons.Default.DeleteSweep, contentDescription = "Bersihkan", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            // Results List Scrollable Pane
            if (uiState.results.isNotEmpty()) {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    uiState.results.forEach { result ->
                        ResultCard(result)
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color(0xFF14143C).copy(alpha = 0.4f), shape = RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterFrames,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.2f),
                            modifier = Modifier.size(64.dp)
                        )
                        Text(
                            text = "Belum ada hasil pemrosesan.",
                            color = Color.White.copy(alpha = 0.4f),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ResultCard(result: OcrResult) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.ListAlt, contentDescription = null, tint = AuroraCyan)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = result.imageUri,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "${result.durationMillis} ms",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StellarPink,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SelectionContainer {
                Text(
                    text = result.processedText.ifBlank { "Tidak ada teks yang terdeteksi" },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (result.processedText.isBlank()) Color.White.copy(alpha = 0.4f) else Color.White
                )
            }
        }
    }
}

// Emulate simple Selection Container as custom selection isn't strictly required but nice to have.
// We can easily use standard Box or text selection wrappers if needed.
@Composable
fun SelectionContainer(content: @Composable () -> Unit) {
    Box {
        content()
    }
}

@Composable
fun SettingsScreen(
    uiState: MainViewModel.UiState,
    viewModel: MainViewModel
) {
    val scrollState = rememberScrollState()

    var apiKey by remember { mutableStateOf(uiState.apiKey) }
    var model by remember { mutableStateOf(uiState.model) }
    var fallbackModel by remember { mutableStateOf(uiState.fallbackModel) }
    var customApiEndpoint by remember { mutableStateOf(uiState.customApiEndpoint) }
    var legendBubbleRound by remember { mutableStateOf(uiState.legendBubbleRound) }
    var legendBubbleSquare by remember { mutableStateOf(uiState.legendBubbleSquare) }
    var customLegend by remember { mutableStateOf(uiState.customLegend) }
    var legendOutside by remember { mutableStateOf(uiState.legendOutside) }
    var panelHeaderFormat by remember { mutableStateOf(uiState.panelHeaderFormat) }
    var legendOverride by remember { mutableStateOf(uiState.legendOverride) }

    LaunchedEffect(uiState.apiKey) {
        if (apiKey != uiState.apiKey) {
            apiKey = uiState.apiKey
        }
    }
    LaunchedEffect(uiState.model) {
        if (model != uiState.model) {
            model = uiState.model
        }
    }
    LaunchedEffect(uiState.fallbackModel) {
        if (fallbackModel != uiState.fallbackModel) {
            fallbackModel = uiState.fallbackModel
        }
    }
    LaunchedEffect(uiState.customApiEndpoint) {
        if (customApiEndpoint != uiState.customApiEndpoint) {
            customApiEndpoint = uiState.customApiEndpoint
        }
    }
    LaunchedEffect(uiState.apiProvider) {
        if (uiState.apiProvider == "sumopod") {
            viewModel.refreshSumopodBalance(apiKey.ifBlank { uiState.apiKey })
        }
    }
    LaunchedEffect(uiState.legendBubbleRound) {
        if (legendBubbleRound != uiState.legendBubbleRound) {
            legendBubbleRound = uiState.legendBubbleRound
        }
    }
    LaunchedEffect(uiState.legendBubbleSquare) {
        if (legendBubbleSquare != uiState.legendBubbleSquare) {
            legendBubbleSquare = uiState.legendBubbleSquare
        }
    }
    LaunchedEffect(uiState.customLegend) {
        if (customLegend != uiState.customLegend) {
            customLegend = uiState.customLegend
        }
    }
    LaunchedEffect(uiState.legendOutside) {
        if (legendOutside != uiState.legendOutside) {
            legendOutside = uiState.legendOutside
        }
    }
    LaunchedEffect(uiState.panelHeaderFormat) {
        if (panelHeaderFormat != uiState.panelHeaderFormat) {
            panelHeaderFormat = uiState.panelHeaderFormat
        }
    }
    LaunchedEffect(uiState.legendOverride) {
        if (legendOverride != uiState.legendOverride) {
            legendOverride = uiState.legendOverride
        }
    }

    var apiKeyVisible by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Text(
            text = "Pengaturan Konfigurasi",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = AuroraCyan
        )

        // PANEL HEADER FORMAT CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Format Awalan Panel",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                OutlinedTextField(
                    value = panelHeaderFormat,
                    onValueChange = {
                        panelHeaderFormat = it
                        viewModel.updatePanelHeaderFormat(it)
                    },
                    label = { Text("Format Awalan Output") },
                    placeholder = { Text("Panel {num}") },
                    supportingText = {
                        Text(
                            text = "Variabel: {num} (nomor), {name} (nama file), {ext} (ekstensi), {path} (path lengkap)",
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AuroraCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                    ),
                    singleLine = true
                )
            }
        }

        // COMIC MODE CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Mode Komik",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modes = listOf("manhwa" to "Mode Manhwa", "manga" to "Mode Manga")
                    modes.forEach { (id, label) ->
                        val isSelected = uiState.comicMode == id
                        OutlinedButton(
                            onClick = { viewModel.updateComicMode(id) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) CosmicPurple.copy(alpha = 0.4f) else Color.Transparent,
                                contentColor = if (isSelected) Color.White else Color.White.copy(alpha = 0.6f)
                            ),
                            border = ButtonDefaults.outlinedButtonBorder.copy(
                                brush = Brush.linearGradient(
                                    colors = if (isSelected) listOf(AuroraCyan, StellarPink) else listOf(Color.White.copy(alpha = 0.2f), Color.White.copy(alpha = 0.2f))
                                )
                            )
                        ) {
                            Text(text = label)
                        }
                    }
                }

            }
        }

        // API CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Koneksi API",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                // Provider selection
                Text("Provider API:", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val providers = listOf("gemini" to "Gemini", "sumopod" to "Sumopod", "custom" to "Custom")
                    providers.forEach { (id, label) ->
                        val isSelected = uiState.apiProvider == id
                        OutlinedButton(
                            onClick = { viewModel.updateApiProvider(id) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) CosmicPurple.copy(alpha = 0.4f) else Color.Transparent,
                                contentColor = if (isSelected) Color.White else Color.White.copy(alpha = 0.6f)
                            ),
                            border = ButtonDefaults.outlinedButtonBorder.copy(
                                brush = Brush.linearGradient(
                                    colors = if (isSelected) listOf(AuroraCyan, StellarPink) else listOf(Color.White.copy(alpha = 0.2f), Color.White.copy(alpha = 0.2f))
                                )
                            )
                        ) {
                            Text(
                                text = label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (uiState.apiProvider == "custom") {
                    OutlinedTextField(
                        value = customApiEndpoint,
                        onValueChange = {
                            customApiEndpoint = it
                            viewModel.updateCustomApiEndpoint(it)
                        },
                        label = { Text("API Endpoint") },
                        placeholder = { Text("https://api.openai.com/v1/chat/completions") },
                        supportingText = {
                            Text(
                                text = "Endpoint OpenAI-compatible (contoh: https://api.openai.com/v1/chat/completions)",
                                color = Color.White.copy(alpha = 0.6f)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AuroraCyan,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                        ),
                        singleLine = true
                    )
                }

                // API Key Text Field
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        viewModel.updateApiKey(it)
                    },
                    label = {
                        Text(
                            when (uiState.apiProvider) {
                                "gemini" -> "API Key Gemini"
                                "sumopod" -> "Sumopod Token"
                                else -> "API Key"
                            }
                        )
                    },
                    visualTransformation = if (apiKeyVisible) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                            Icon(
                                imageVector = if (apiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (apiKeyVisible) "Sembunyikan" else "Tampilkan",
                                tint = Color.White
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AuroraCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                    ),
                    singleLine = true
                )

                // Model Text Field
                OutlinedTextField(
                    value = model,
                    onValueChange = {
                        model = it
                        viewModel.updateModel(it)
                    },
                    label = { Text("Nama Model") },
                    placeholder = {
                        Text(
                            when (uiState.apiProvider) {
                                "gemini" -> "gemini-3.1-flash-lite"
                                "sumopod" -> "gemini/gemini-3.1-flash-lite"
                                else -> "gpt-4o-mini"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AuroraCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                    ),
                    singleLine = true
                )
                Text(
                    text = "Bawaan: gemini-3.1-flash-lite. Pastikan model yang dimasukkan mendukung input gambar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.5f)
                )

                if (uiState.apiProvider == "sumopod") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MidnightBlue.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = AuroraCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Balance Sumopod",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.refreshSumopodBalance(apiKey) },
                                    enabled = !uiState.sumopodBalance.isLoading,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Perbarui Balance",
                                        tint = AuroraCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            val balanceState = uiState.sumopodBalance
                            when {
                                balanceState.isLoading -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = AuroraCyan
                                        )
                                        Text(
                                            text = "Memuat balance...",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                                balanceState.error != null -> {
                                    Text(
                                        text = balanceState.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                balanceState.balance != null -> {
                                    Text(
                                        text = String.format(Locale.US, "$%.2f", balanceState.balance),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = AuroraCyan
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "Tekan refresh untuk memuat balance.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = fallbackModel,
                        onValueChange = {
                            fallbackModel = it
                            viewModel.updateFallbackModel(it)
                        },
                        label = { Text("Model Fallback") },
                        placeholder = { Text("gpt-5.6-luna") },
                        supportingText = {
                            Text(
                                text = "Model otomatis yang digunakan bila model utama tidak mengembalikan teks.",
                                color = Color.White.copy(alpha = 0.6f)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AuroraCyan,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                        ),
                        singleLine = true
                    )
                }
            }
        }

        // IMAGE SLICING CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Segmentasi Gambar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Aktifkan Pemotongan Gambar Vertikal", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Memotong halaman webtoon yang panjang menjadi beberapa segmen agar resolusi tetap terjaga dan tidak terpotong batasan API.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = uiState.sliceEnabled,
                        onCheckedChange = viewModel::updateSliceEnabled,
                        colors = SwitchDefaults.colors(checkedThumbColor = AuroraCyan, checkedTrackColor = CosmicPurple)
                    )
                }

                if (uiState.sliceEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Tinggi Target Segmen (px):", fontWeight = FontWeight.SemiBold)
                            Text("${uiState.sliceHeight} px", color = AuroraCyan, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = uiState.sliceHeight.toFloat(),
                            onValueChange = { viewModel.updateSliceHeight(it.toInt()) },
                            valueRange = 400f..4500f,
                            colors = SliderDefaults.colors(
                                thumbColor = AuroraCyan,
                                activeTrackColor = CosmicPurple,
                                inactiveTrackColor = Color.White.copy(alpha = 0.1f)
                            )
                        )
                    }
                }

                // Batch Size Field
                var batchSizeStr by remember { mutableStateOf(uiState.batchSize.toString()) }
                LaunchedEffect(uiState.batchSize) {
                    if (batchSizeStr != uiState.batchSize.toString()) {
                        batchSizeStr = uiState.batchSize.toString()
                    }
                }

                OutlinedTextField(
                    value = batchSizeStr,
                    onValueChange = { input ->
                        val filtered = input.filter { it.isDigit() }
                        batchSizeStr = filtered
                        val parsed = filtered.toIntOrNull()?.coerceAtLeast(1) ?: 5
                        viewModel.updateBatchSize(parsed)
                    },
                    label = { Text("Batch Size (segmen per batch)") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AuroraCyan,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                    )
                )

                // Filters
                Text("Sertakan Legend di Output:", fontWeight = FontWeight.SemiBold, color = StellarPink)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = uiState.includeBubbleRound,
                            onCheckedChange = { viewModel.updateIncludeBubbleRound(it) },
                            colors = CheckboxDefaults.colors(checkedColor = AuroraCyan)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bubble Bulat")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = uiState.includeBubbleSquare,
                            onCheckedChange = { viewModel.updateIncludeBubbleSquare(it) },
                            colors = CheckboxDefaults.colors(checkedColor = AuroraCyan)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bubble Kotak")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = uiState.includeSFX,
                            onCheckedChange = { viewModel.updateIncludeSFX(it) },
                            colors = CheckboxDefaults.colors(checkedColor = AuroraCyan)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("SFX")
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = uiState.includeOutside,
                            onCheckedChange = { viewModel.updateIncludeOutside(it) },
                            colors = CheckboxDefaults.colors(checkedColor = AuroraCyan)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Luar Bubble")
                    }
                }
            }
        }

        // OUTPUT LEGEND CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Legenda Output",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                Text(
                    text = "Ganti penanda legenda tipe bubble untuk hasil normalisasi teks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f)
                )

                Text(
                    text = "Override Legenda:",
                    fontWeight = FontWeight.SemiBold,
                    color = StellarPink
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val overrideOptions = listOf(
                        "default" to "Bawaan",
                        "none" to "Tanpa Legenda",
                        "strip" to "Garis Strip",
                        "number" to "Urutan Angka"
                    )
                    overrideOptions.forEach { (id, label) ->
                        val isSelected = legendOverride == id
                        OutlinedButton(
                            onClick = {
                                legendOverride = id
                                viewModel.updateLegendOverride(id)
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) CosmicPurple.copy(alpha = 0.4f) else Color.Transparent,
                                contentColor = if (isSelected) Color.White else Color.White.copy(alpha = 0.6f)
                            ),
                            border = ButtonDefaults.outlinedButtonBorder.copy(
                                brush = Brush.linearGradient(
                                    colors = if (isSelected) listOf(AuroraCyan, StellarPink) else listOf(Color.White.copy(alpha = 0.2f), Color.White.copy(alpha = 0.2f))
                                )
                            )
                        ) {
                            Text(text = label)
                        }
                    }
                }

                val legends = listOf(
                    Triple("Bubble Bulat", legendBubbleRound, { newValue: String ->
                        legendBubbleRound = newValue
                        viewModel.updateLegendBubbleRound(newValue)
                    }),
                    Triple("Bubble Kotak", legendBubbleSquare, { newValue: String ->
                        legendBubbleSquare = newValue
                        viewModel.updateLegendBubbleSquare(newValue)
                    }),
                    Triple("Efek Suara (SFX)", customLegend, { newValue: String ->
                        customLegend = newValue
                        viewModel.updateCustomLegend(newValue)
                    }),
                    Triple("Teks Luar Bubble", legendOutside, { newValue: String ->
                        legendOutside = newValue
                        viewModel.updateLegendOutside(newValue)
                    })
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    legends.take(2).forEach { (label, value, onUpdate) ->
                        OutlinedTextField(
                            value = value,
                            onValueChange = onUpdate,
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AuroraCyan,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    legends.drop(2).forEach { (label, value, onUpdate) ->
                        OutlinedTextField(
                            value = value,
                            onValueChange = onUpdate,
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AuroraCyan,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.2f)
                            )
                        )
                    }
                }
            }
        }

        // OFFLINE POST-PROCESSING CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Post-Processing (Offline)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                        Text("Auto Koreksi Spasi Korea (Kiwi)", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Memperbaiki hasil OCR Korea yang dempet/tanpa spasi secara otomatis menggunakan Kiwi. Berjalan 100% offline di perangkat (bukan diproses AI).",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = uiState.koreanSpacingEnabled,
                        onCheckedChange = viewModel::updateKoreanSpacingEnabled,
                        colors = SwitchDefaults.colors(checkedThumbColor = AuroraCyan, checkedTrackColor = CosmicPurple)
                    )
                }

                Text(
                    text = "Khusus bahasa Korea (Hangul) saja. Nonaktif secara bawaan karena teks dempet jarang terjadi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AuroraCyan
                )
            }
        }

        // CLOUD TOKEN OPTIMIZATION CONFIGURATION
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    text = "Optimasi Token Cloud",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StellarPink
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                        Text("Kompresi Gambar (Max 1080px + JPEG 80)", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Perkecil lebar gambar menjadi maksimal 1080px dan kompres ke JPEG 80% apabila lebar gambar melebihi 1080px.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = uiState.imageCompressionEnabled,
                        onCheckedChange = viewModel::updateImageCompressionEnabled,
                        colors = SwitchDefaults.colors(checkedThumbColor = AuroraCyan, checkedTrackColor = CosmicPurple)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                        Text("Trim Space Polos", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Pangkas jarak kosong polos (putih/hitam) yang terlalu panjang antar panel sebelum pemotongan segmen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = uiState.trimBlankSpaceEnabled,
                        onCheckedChange = viewModel::updateTrimBlankSpaceEnabled,
                        colors = SwitchDefaults.colors(checkedThumbColor = AuroraCyan, checkedTrackColor = CosmicPurple)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                        Text("Matikan Thinking Token", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Nonaktifkan atau minimalkan token berpikir (thinking/reasoning) pada model AI untuk menghemat output token.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.6f)
                        )
                    }
                    Switch(
                        checked = uiState.disableThinkingEnabled,
                        onCheckedChange = viewModel::updateDisableThinkingEnabled,
                        colors = SwitchDefaults.colors(checkedThumbColor = AuroraCyan, checkedTrackColor = CosmicPurple)
                    )
                }
            }
        }

        // HISTORY CONFIGURATION / VIEW
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14143C).copy(alpha = 0.85f)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Riwayat OCR",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = StellarPink
                    )

                    if (uiState.ocrHistory.isNotEmpty()) {
                        Button(
                            onClick = { viewModel.clearHistory() },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Bersihkan Riwayat", modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Hapus Riwayat")
                        }
                    }
                }

                if (uiState.ocrHistory.isEmpty()) {
                    Text(
                        text = "Belum ada riwayat pemrosesan.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.4f)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        uiState.ocrHistory.forEach { historyItem ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1F1F4D).copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = historyItem.timestamp,
                                            fontWeight = FontWeight.Bold,
                                            color = AuroraCyan,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = historyItem.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.8f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            val sanitizedDate = historyItem.timestamp.replace(" ", "_").replace(":", "-")
                                            val defaultFilename = "ocr_history_$sanitizedDate.txt"
                                            val saveFile = saveFileDialog(defaultFilename = defaultFilename)
                                            if (saveFile != null) {
                                                val finalFile = if (saveFile.name.lowercase().endsWith(".txt")) {
                                                    saveFile
                                                } else {
                                                    File(saveFile.parent, saveFile.name + ".txt")
                                                }
                                                try {
                                                    finalFile.writeText(historyItem.text)
                                                    viewModel.setLastSavedPath(finalFile.absolutePath)
                                                } catch (e: Exception) {
                                                    e.printStackTrace()
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FileDownload,
                                            contentDescription = "Unduh Ulang",
                                            tint = AuroraCyan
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
}

// Clipboard copying utility using Java AWT
fun copyToClipboard(text: String) {
    try {
        val selection = StringSelection(text)
        Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

// Native AWT Windows File Dialog implementations for flawless Windows support
fun pickSingleFile(): File? {
    val dialog = FileDialog(null as Frame?, "Pilih Gambar", FileDialog.LOAD).apply {
        setFilenameFilter { _, name ->
            val lower = name.lowercase()
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
        }
        isVisible = true
    }
    val file = dialog.file ?: return null
    return File(dialog.directory, file)
}

fun pickMultipleFiles(): List<File> {
    val dialog = FileDialog(null as Frame?, "Pilih Banyak Gambar", FileDialog.LOAD).apply {
        isMultipleMode = true
        setFilenameFilter { _, name ->
            val lower = name.lowercase()
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")
        }
        isVisible = true
    }
    return dialog.files.toList()
}

fun saveFileDialog(defaultFilename: String): File? {
    val dialog = FileDialog(null as Frame?, "Simpan Hasil Teks", FileDialog.SAVE).apply {
        file = defaultFilename
        isVisible = true
    }
    val file = dialog.file ?: return null
    return File(dialog.directory, file)
}
