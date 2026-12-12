package com.example.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AccountStatus
import com.example.model.CheckFilter
import com.example.model.CheckSpeed
import com.example.model.ConcurrencyMode
import com.example.model.SocialPlatform
import com.example.model.UsernameCheckItem
import com.example.model.UsernameParser
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.MonoFontFamily
import com.example.viewmodel.CheckerUiState
import com.example.viewmodel.CheckerViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckerScreen(viewModel: CheckerViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val webEngine by viewModel.webEngineState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Keep screen awake during active serial batch checks
    DisposableEffect(uiState.isRunning) {
        val window = (context as? Activity)?.window
        if (uiState.isRunning) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(uiState.statusBannerMessage) {
        val msg = uiState.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    // Zero-permission SAF TXT importer for bulk username lists
    val importTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.onSuccess { text ->
                if (!text.isNullOrBlank()) {
                    viewModel.appendImportedText(text, startImmediately = false)
                } else {
                    scope.launch { snackbarHostState.showSnackbar("Selected file is empty.") }
                }
            }.onFailure {
                scope.launch { snackbarHostState.showSnackbar("Could not read selected file.") }
            }
        }
    }

    // Zero-permission SAF CSV exporter
    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(viewModel.buildFullReportCsv())
                }
            }.onSuccess {
                scope.launch { snackbarHostState.showSnackbar("Report exported successfully.") }
            }.onFailure {
                scope.launch { snackbarHostState.showSnackbar("Export failed.") }
            }
        }
    }

    val pendingParsedCount = remember(uiState.rawInput, uiState.selectedPlatform, uiState.items) {
        val existingKeys = uiState.items.map { "${it.platform.name}:${it.username.lowercase()}" }.toSet()
        UsernameParser.parseBatchTargets(
            rawInput = uiState.rawInput,
            defaultPlatform = uiState.selectedPlatform,
            existingKeys = existingKeys,
        ).size
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.secondary,
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "X",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = "Fast X & Instagram verifier",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (uiState.items.isNotEmpty()) {
                        ExportMenuButton(
                            onCopyExists = {
                                val text = viewModel.buildUsernamesListForCopy(CheckFilter.EXISTS)
                                copyToClipboard(context, "X Exists", text)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (text.isBlank()) "No existing usernames to copy."
                                        else "Copied ${uiState.existsCount} existing username(s)."
                                    )
                                }
                            },
                            onCopyMissing = {
                                val text = viewModel.buildUsernamesListForCopy(CheckFilter.NOT_FOUND)
                                copyToClipboard(context, "X Not Found", text)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        if (text.isBlank()) "No non-existent usernames to copy."
                                        else "Copied ${uiState.notFoundCount} non-existent username(s)."
                                    )
                                }
                            },
                            onExportCsv = {
                                exportCsvLauncher.launch("x_username_check_results.csv")
                            },
                            onShareText = {
                                val text = viewModel.buildUsernamesListForCopy(uiState.selectedFilter)
                                if (text.isNotBlank()) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share Usernames"))
                                }
                            },
                            onClearAll = { viewModel.clearAll() },
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWideLayout = maxWidth >= 760.dp

            Column(modifier = Modifier.fillMaxSize()) {
                // Only attach the shared WebView once lazily initialized (when Live Web is toggled
                // on or a WebView fallback check is triggered), preventing startup Chromium overhead.
                val activeWebEngine = if (uiState.showLiveMonitor) {
                    webEngine ?: viewModel.getOrCreateWebEngineSync()
                } else {
                    webEngine
                }
                if (activeWebEngine != null) {
                    LiveWebEngineHost(
                        engine = activeWebEngine,
                        visible = uiState.showLiveMonitor,
                        onClose = { viewModel.toggleLiveMonitor() },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }

                if (isWideLayout) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(0.45f)
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item {
                                UsernameInputCard(
                                    rawInput = uiState.rawInput,
                                    selectedPlatform = uiState.selectedPlatform,
                                    pendingCount = pendingParsedCount,
                                    isRunning = uiState.isRunning,
                                    selectedSpeed = uiState.selectedSpeed,
                                    concurrencyMode = uiState.concurrencyMode,
                                    onPlatformSelect = viewModel::selectPlatform,
                                    onInputChange = viewModel::onRawInputChanged,
                                    onPasteClick = {
                                        val pasted = readFromClipboard(context)
                                        if (!pasted.isNullOrBlank()) {
                                            val updated = if (uiState.rawInput.isBlank()) pasted
                                            else "${uiState.rawInput.trimEnd()}\n$pasted"
                                            viewModel.onRawInputChanged(updated)
                                        } else {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Clipboard is empty.")
                                            }
                                        }
                                    },
                                    onImportClick = {
                                        importTxtLauncher.launch(arrayOf("text/plain", "text/csv", "*/*"))
                                    },
                                    onSpeedSelect = viewModel::selectSpeed,
                                    onConcurrencySelect = viewModel::selectConcurrency,
                                    onStartCheck = { viewModel.enqueueFromInputAndStart(true) },
                                    onClearInput = { viewModel.onRawInputChanged("") },
                                )
                            }
                            if (uiState.items.isNotEmpty()) {
                                item {
                                    SerialControlCard(
                                        uiState = uiState,
                                        onTogglePauseResume = {
                                            if (uiState.isRunning) viewModel.pauseQueue()
                                            else viewModel.startSerialQueue()
                                        },
                                        onToggleLiveMonitor = viewModel::toggleLiveMonitor,
                                        onRetryErrors = viewModel::retryAllFailed,
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(0.55f)
                                .fillMaxHeight()
                        ) {
                            ResultsSection(
                                uiState = uiState,
                                onSelectFilter = viewModel::selectFilter,
                                onItemClick = viewModel::openPreview,
                                onRetryItem = viewModel::retryItem,
                                onRemoveItem = viewModel::removeItem,
                                onCopyUsername = { handle ->
                                    copyToClipboard(context, "Username", handle)
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Copied @$handle")
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            UsernameInputCard(
                                rawInput = uiState.rawInput,
                                selectedPlatform = uiState.selectedPlatform,
                                pendingCount = pendingParsedCount,
                                isRunning = uiState.isRunning,
                                selectedSpeed = uiState.selectedSpeed,
                                concurrencyMode = uiState.concurrencyMode,
                                onPlatformSelect = viewModel::selectPlatform,
                                onInputChange = viewModel::onRawInputChanged,
                                onPasteClick = {
                                    val pasted = readFromClipboard(context)
                                    if (!pasted.isNullOrBlank()) {
                                        val updated = if (uiState.rawInput.isBlank()) pasted
                                        else "${uiState.rawInput.trimEnd()}\n$pasted"
                                        viewModel.onRawInputChanged(updated)
                                    } else {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Clipboard is empty.")
                                        }
                                    }
                                },
                                onImportClick = {
                                    importTxtLauncher.launch(arrayOf("text/plain", "text/csv", "*/*"))
                                },
                                onSpeedSelect = viewModel::selectSpeed,
                                onConcurrencySelect = viewModel::selectConcurrency,
                                onStartCheck = { viewModel.enqueueFromInputAndStart(true) },
                                onClearInput = { viewModel.onRawInputChanged("") },
                            )
                        }

                        if (uiState.items.isNotEmpty()) {
                            item {
                                SerialControlCard(
                                    uiState = uiState,
                                    onTogglePauseResume = {
                                        if (uiState.isRunning) viewModel.pauseQueue()
                                        else viewModel.startSerialQueue()
                                    },
                                    onToggleLiveMonitor = viewModel::toggleLiveMonitor,
                                    onRetryErrors = viewModel::retryAllFailed,
                                )
                            }

                            item {
                                FilterChipsBar(
                                    uiState = uiState,
                                    selectedFilter = uiState.selectedFilter,
                                    onSelectFilter = viewModel::selectFilter,
                                )
                            }

                            val displayed = uiState.filteredItems
                            if (displayed.isEmpty()) {
                                item {
                                    EmptyFilterStateCard(filter = uiState.selectedFilter)
                                }
                            } else {
                                items(
                                    items = displayed,
                                    key = { it.id },
                                ) { item ->
                                    UsernameResultRow(
                                        item = item,
                                        onClick = { viewModel.openPreview(item) },
                                        onRetry = { viewModel.retryItem(item.id) },
                                        onRemove = { viewModel.removeItem(item.id) },
                                        onCopy = {
                                            copyToClipboard(context, "Username", item.username)
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Copied @${item.username}")
                                            }
                                        },
                                    )
                                }
                            }
                        } else {
                            item {
                                EmptyQueueStateCard()
                            }
                        }
                    }
                }
            }
        }
    }

    val previewTarget = uiState.previewItem
    if (previewTarget != null) {
        ProfilePreviewDialog(
            item = previewTarget,
            onDismiss = viewModel::closePreview,
        )
    }
}

@Composable
private fun LiveWebEngineHost(
    engine: com.example.checker.XAccountWebViewEngine,
    visible: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentUrl by engine.currentUrl.collectAsStateWithLifecycle()
    val progress by engine.pageProgress.collectAsStateWithLifecycle()
    val webView = engine.webView
    val containerModifier = if (visible) {
        modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(16.dp))
    } else {
        Modifier
            .size(1.dp)
            .alpha(0f)
    }

    Surface(
        modifier = containerModifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = if (visible) BorderStroke(1.dp, MaterialTheme.colorScheme.outline) else null,
        tonalElevation = if (visible) 2.dp else 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (visible) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = currentUrl.removePrefix("https://"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("close_live_monitor_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                }
            }

            Box(
                modifier = if (visible) {
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                } else {
                    Modifier.size(1.dp)
                }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                        factory = {
                            (webView.parent as? ViewGroup)?.removeView(webView)
                            FrameLayout(it).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                addView(
                                    webView,
                                    ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                )
                            }
                        },
                        onRelease = { container ->
                            container.removeView(webView)
                        }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UsernameInputCard(
    rawInput: String,
    selectedPlatform: SocialPlatform,
    pendingCount: Int,
    isRunning: Boolean,
    selectedSpeed: CheckSpeed,
    concurrencyMode: ConcurrencyMode,
    onPlatformSelect: (SocialPlatform) -> Unit,
    onInputChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onImportClick: () -> Unit,
    onSpeedSelect: (CheckSpeed) -> Unit,
    onConcurrencySelect: (ConcurrencyMode) -> Unit,
    onStartCheck: () -> Unit,
    onClearInput: () -> Unit,
) {
    var speedMenuExpanded by remember { mutableStateOf(false) }
    var concurrencyMenuExpanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${selectedPlatform.displayName} Usernames",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Checks ${selectedPlatform.domain}/username (${concurrencyMode.workers} at a time)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pendingCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "$pendingCount ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                SocialPlatform.entries.forEachIndexed { index, platform ->
                    SegmentedButton(
                        selected = selectedPlatform == platform,
                        onClick = { onPlatformSelect(platform) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = SocialPlatform.entries.size,
                        ),
                        modifier = Modifier.testTag("platform_chip_${platform.name.lowercase()}"),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    ) {
                        Text(
                            text = "${platform.displayName} (${platform.domain})",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = rawInput,
                onValueChange = onInputChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("username_batch_input"),
                minLines = 3,
                maxLines = 6,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = MonoFontFamily),
                placeholder = {
                    val placeholderText = when (selectedPlatform) {
                        SocialPlatform.X -> "elonmusk\ndjiddugdvs\n@jack, x.com/nasa"
                        SocialPlatform.INSTAGRAM -> "rajeexv.nazarre\ninstagram\n@natgeo, instagram.com/nasa"
                    }
                    Text(
                        text = placeholderText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                ),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onPasteClick,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("paste_usernames_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Paste", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = onImportClick,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("import_txt_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Import .txt", style = MaterialTheme.typography.labelMedium)
                }

                Box {
                    OutlinedButton(
                        onClick = { concurrencyMenuExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("concurrency_selector_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(concurrencyMode.label, style = MaterialTheme.typography.labelMedium)
                    }

                    DropdownMenu(
                        expanded = concurrencyMenuExpanded,
                        onDismissRequest = { concurrencyMenuExpanded = false },
                    ) {
                        ConcurrencyMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                onClick = {
                                    onConcurrencySelect(mode)
                                    concurrencyMenuExpanded = false
                                },
                                leadingIcon = {
                                    if (mode == concurrencyMode) {
                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                }
                            )
                        }
                    }
                }

                Box {
                    OutlinedButton(
                        onClick = { speedMenuExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("speed_selector_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(selectedSpeed.label, style = MaterialTheme.typography.labelMedium)
                    }

                    DropdownMenu(
                        expanded = speedMenuExpanded,
                        onDismissRequest = { speedMenuExpanded = false },
                    ) {
                        CheckSpeed.entries.forEach { speed ->
                            DropdownMenuItem(
                                text = { Text(speed.label) },
                                onClick = {
                                    onSpeedSelect(speed)
                                    speedMenuExpanded = false
                                },
                                leadingIcon = {
                                    if (speed == selectedSpeed) {
                                        Icon(Icons.Rounded.Check, contentDescription = null)
                                    }
                                }
                            )
                        }
                    }
                }

                if (rawInput.isNotEmpty()) {
                    TextButton(
                        onClick = onClearInput,
                        modifier = Modifier.testTag("clear_input_button"),
                    ) {
                        Text("Clear")
                    }
                }
            }

            Button(
                onClick = onStartCheck,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("start_check_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        isRunning && pendingCount > 0 -> "Add $pendingCount to Running Queue"
                        pendingCount > 0 -> "Check $pendingCount Username${if (pendingCount == 1) "" else "s"} (${concurrencyMode.label})"
                        else -> "Start Fast Check"
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun SerialControlCard(
    uiState: CheckerUiState,
    onTogglePauseResume: () -> Unit,
    onToggleLiveMonitor: () -> Unit,
    onRetryErrors: () -> Unit,
) {
    val total = uiState.totalCount.coerceAtLeast(1)
    val done = uiState.completedCount
    val progressFraction = done.toFloat() / total.toFloat()

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val active = uiState.checkingUsernames
                    val titleText = when {
                        uiState.isRunning && active.isNotEmpty() ->
                            "Checking ${active.size} • $done/${uiState.totalCount} done"
                        uiState.hasQueuedItems ->
                            "Paused • $done / ${uiState.totalCount} checked"
                        else ->
                            "Completed • ${uiState.totalCount} checked"
                    }
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (uiState.isRunning && active.isNotEmpty()) {
                        Text(
                            text = active.joinToString(", ") { "@$it" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onToggleLiveMonitor,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("toggle_live_monitor_button"),
                    ) {
                        Icon(
                            imageVector = if (uiState.showLiveMonitor) Icons.Rounded.VisibilityOff
                            else Icons.Rounded.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (uiState.showLiveMonitor) "Hide Web" else "Live Web",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }

                    if (uiState.isRunning || uiState.hasQueuedItems) {
                        Button(
                            onClick = onTogglePauseResume,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("pause_resume_button"),
                        ) {
                            Icon(
                                imageVector = if (uiState.isRunning) Icons.Rounded.Pause
                                else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (uiState.isRunning) "Pause" else "Resume",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }

            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )

            AnimatedVisibility(
                visible = !uiState.isRunning && uiState.hasErrorItems,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                TextButton(
                    onClick = onRetryErrors,
                    modifier = Modifier.testTag("retry_all_errors_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Retry failed checks")
                }
            }
        }
    }
}

@Composable
private fun FilterChipsBar(
    uiState: CheckerUiState,
    selectedFilter: CheckFilter,
    onSelectFilter: (CheckFilter) -> Unit,
) {
    val statusColors = LocalStatusColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CheckFilter.entries.forEach { filter ->
            val count = when (filter) {
                CheckFilter.ALL -> uiState.totalCount
                CheckFilter.EXISTS -> uiState.existsCount
                CheckFilter.NOT_FOUND -> uiState.notFoundCount
                CheckFilter.OTHER -> uiState.pendingOrErrorCount + uiState.suspendedCount
            }
            val selected = selectedFilter == filter
            val selectedContainer = when (filter) {
                CheckFilter.EXISTS -> statusColors.existsContainer
                CheckFilter.NOT_FOUND -> statusColors.missingContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            }
            val selectedLabelColor = when (filter) {
                CheckFilter.EXISTS -> statusColors.exists
                CheckFilter.NOT_FOUND -> statusColors.missing
                else -> MaterialTheme.colorScheme.onPrimaryContainer
            }

            FilterChip(
                selected = selected,
                onClick = { onSelectFilter(filter) },
                modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}"),
                label = {
                    Text(
                        text = "${filter.label} ($count)",
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                leadingIcon = when (filter) {
                    CheckFilter.EXISTS -> {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = statusColors.exists,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    CheckFilter.NOT_FOUND -> {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = statusColors.missing,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    else -> null
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = selectedContainer,
                    selectedLabelColor = selectedLabelColor,
                ),
            )
        }
    }
}

@Composable
private fun ResultsSection(
    uiState: CheckerUiState,
    onSelectFilter: (CheckFilter) -> Unit,
    onItemClick: (UsernameCheckItem) -> Unit,
    onRetryItem: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onCopyUsername: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (uiState.items.isNotEmpty()) {
            FilterChipsBar(
                uiState = uiState,
                selectedFilter = uiState.selectedFilter,
                onSelectFilter = onSelectFilter,
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val displayed = uiState.filteredItems
                if (displayed.isEmpty()) {
                    item { EmptyFilterStateCard(filter = uiState.selectedFilter) }
                } else {
                    items(items = displayed, key = { it.id }) { item ->
                        UsernameResultRow(
                            item = item,
                            onClick = { onItemClick(item) },
                            onRetry = { onRetryItem(item.id) },
                            onRemove = { onRemoveItem(item.id) },
                            onCopy = { onCopyUsername(item.username) },
                        )
                    }
                }
            }
        } else {
            EmptyQueueStateCard()
        }
    }
}

@Composable
private fun UsernameResultRow(
    item: UsernameCheckItem,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onCopy: () -> Unit,
) {
    val statusColors = LocalStatusColors.current

    val borderColor = when (item.status) {
        AccountStatus.EXISTS -> statusColors.exists.copy(alpha = 0.4f)
        AccountStatus.NOT_FOUND -> statusColors.missing.copy(alpha = 0.4f)
        AccountStatus.CHECKING -> MaterialTheme.colorScheme.primary
        AccountStatus.SUSPENDED -> statusColors.warning.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outline
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("result_row_${item.username}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Serial index pill
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = "#${item.index}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                )
            }

            // Username + platform url link + status detail
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = item.platform.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = "@${item.username}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = item.displayUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.detail.isNotBlank()) {
                    val detailColor = when (item.status) {
                        AccountStatus.EXISTS -> statusColors.exists
                        AccountStatus.NOT_FOUND -> statusColors.missing
                        AccountStatus.SUSPENDED -> statusColors.warning
                        AccountStatus.ERROR -> statusColors.warning
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(
                        text = item.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = detailColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Copy & Retry/Delete quick icon
            if (item.status == AccountStatus.ERROR) {
                IconButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("retry_item_${item.username}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("copy_item_${item.username}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Clear Checkmark (✓) or Cross (✗) Status Indicator right beside the username
            StatusBadgeIcon(
                status = item.status,
                onRemoveWhenQueued = onRemove,
            )
        }
    }
}

@Composable
private fun StatusBadgeIcon(
    status: AccountStatus,
    onRemoveWhenQueued: () -> Unit,
) {
    val statusColors = LocalStatusColors.current

    when (status) {
        AccountStatus.EXISTS -> {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(statusColors.existsContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.cd_exists),
                    tint = statusColors.exists,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        AccountStatus.NOT_FOUND -> {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(statusColors.missingContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_not_found),
                    tint = statusColors.missing,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        AccountStatus.SUSPENDED -> {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(statusColors.warningContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = stringResource(R.string.cd_suspended),
                    tint = statusColors.warning,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        AccountStatus.CHECKING -> {
            Box(
                modifier = Modifier.size(38.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        AccountStatus.QUEUED -> {
            IconButton(
                onClick = onRemoveWhenQueued,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = stringResource(R.string.cd_queued),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        AccountStatus.ERROR -> {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(statusColors.warningContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_error),
                    tint = statusColors.warning,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ExportMenuButton(
    onCopyExists: () -> Unit,
    onCopyMissing: () -> Unit,
    onExportCsv: () -> Unit,
    onShareText: () -> Unit,
    onClearAll: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("export_menu_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "Export and options",
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("Copy Existing (✓)") },
                leadingIcon = { Icon(Icons.Rounded.Check, contentDescription = null) },
                onClick = {
                    expanded = false
                    onCopyExists()
                }
            )
            DropdownMenuItem(
                text = { Text("Copy Not Found (✗)") },
                leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
                onClick = {
                    expanded = false
                    onCopyMissing()
                }
            )
            DropdownMenuItem(
                text = { Text("Export CSV Report") },
                leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                onClick = {
                    expanded = false
                    onExportCsv()
                }
            )
            DropdownMenuItem(
                text = { Text("Share Filtered List") },
                leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                onClick = {
                    expanded = false
                    onShareText()
                }
            )
            DropdownMenuItem(
                text = { Text("Clear Queue") },
                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                onClick = {
                    expanded = false
                    onClearAll()
                }
            )
        }
    }
}

@Composable
private fun EmptyQueueStateCard() {
    val statusColors = LocalStatusColors.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(statusColors.existsContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = statusColors.exists,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(statusColors.missingContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = statusColors.missing,
                    )
                }
            }
            Text(
                text = "Ready for Fast Check",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Choose X or Instagram above, paste one or hundreds of usernames, or import a .txt file. Each handle checks x.com/username or instagram.com/username and shows ✓ or ✗. Tap any row to view the live profile page.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyFilterStateCard(filter: CheckFilter) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Text(
            text = "No usernames in '${filter.label}' yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(20.dp),
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    if (text.isBlank()) return
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun readFromClipboard(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}
