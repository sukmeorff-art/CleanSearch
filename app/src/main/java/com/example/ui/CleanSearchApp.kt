package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.search.engine.NoiseShieldMode
import com.example.search.engine.SearchMode
import com.example.search.engine.SortOrder
import com.example.search.engine.TextAnalysis
import com.example.ui.components.BookmarksSheet
import com.example.ui.components.CorpusExtractionPanel
import com.example.ui.components.EmptyObservatoryState
import com.example.ui.components.FilePreviewSheet
import com.example.ui.components.FilterSidebarContent
import com.example.ui.components.ImageLightboxDialog
import com.example.ui.components.ImageResultGridCard
import com.example.ui.components.LinksAndFilesSheet
import com.example.ui.components.OperatorBuilderSheet
import com.example.ui.components.PageExtractionSheet
import com.example.ui.components.RankingChartsPanel
import com.example.ui.components.SearchHeader
import com.example.ui.components.TtsMiniPlayerBar
import com.example.ui.components.TtsReaderSheet
import com.example.ui.components.WebDocumentResultCard
import com.example.ui.theme.CleanSearchTheme
import com.example.ui.theme.MonoFontFamily
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun CleanSearchApp(
    viewModel: CleanSearchViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val showTtsSheet by viewModel.showTtsSheet.collectAsStateWithLifecycle()
    val ftsMatchedExtractions by viewModel.ftsMatchedExtractions.collectAsStateWithLifecycle()
    val lastCrashReport by viewModel.lastCrashReport.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var showBookmarks by remember { mutableStateOf(false) }
    var showLinksAndFiles by remember { mutableStateOf(false) }
    var showOperatorsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val openSafeUrl: (String) -> Unit = { rawUrl ->
        val safe = TextAnalysis.safeUrl(rawUrl)
        if (safe != null) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safe)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                viewModel.showMessage("No browser available to open link.")
            }
        } else {
            viewModel.showMessage("Blocked unsafe URL scheme.")
        }
    }

    val copyUrlToClipboard: (String) -> Unit = { url ->
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("CleanSearch URL", url))
            viewModel.showMessage("URL copied to clipboard")
        } catch (_: Exception) {
            viewModel.showMessage("Unable to access clipboard")
        }
    }

    val shareText: (String, String) -> Unit = { subject, body ->
        try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
            }
            val chooser = Intent.createChooser(sendIntent, "Share via").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        } catch (_: Exception) {
            copyUrlToClipboard(body)
            viewModel.showMessage("Copied to clipboard (no share target available)")
        }
    }

    // Intercept system back to close overlays/drawer gracefully before exiting app
    BackHandler(
        enabled = showTtsSheet ||
            state.filePreviewContent != null ||
            state.pageExtractionState !is PageExtractionUiState.Idle ||
            state.selectedImageResult != null ||
            showOperatorsSheet ||
            showLinksAndFiles ||
            showBookmarks ||
            drawerState.isOpen
    ) {
        when {
            showTtsSheet -> viewModel.dismissTtsSheet()
            state.filePreviewContent != null -> viewModel.dismissFilePreview()
            state.pageExtractionState !is PageExtractionUiState.Idle -> viewModel.dismissPageExtraction()
            state.selectedImageResult != null -> viewModel.openImageLightbox(null)
            showOperatorsSheet -> showOperatorsSheet = false
            showLinksAndFiles -> showLinksAndFiles = false
            showBookmarks -> showBookmarks = false
            drawerState.isOpen -> scope.launch { drawerState.close() }
        }
    }

    CleanSearchTheme(darkTheme = state.settings.isDarkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedScreen = maxWidth >= 840.dp

            val sidebarComposable: @Composable (Boolean) -> Unit = { showClose ->
                FilterSidebarContent(
                    settings = state.settings,
                    blockedDomains = state.blockedDomains,
                    boostedDomains = state.boostedDomains,
                    connectionState = state.connectionState,
                    showCloseButton = showClose,
                    onClose = { scope.launch { drawerState.close() } },
                    onUpdateInstanceUrl = viewModel::updateInstanceUrl,
                    onUpdateFallbackInstances = viewModel::updateFallbackInstances,
                    onTestConnection = viewModel::testInstanceConnection,
                    onUpdateTimeRange = viewModel::updateTimeRange,
                    onUpdateLanguage = viewModel::updateLanguage,
                    onUpdateSafeSearch = viewModel::updateSafeSearch,
                    onUpdateNoiseShield = viewModel::updateNoiseShieldMode,
                    onUpdateProxyConfig = viewModel::updateProxyConfig,
                    onApplyPreset = viewModel::applyRankingPreset,
                    onUpdateRankingConfig = viewModel::updateRankingConfig,
                    onUpdateExtractionConfig = viewModel::updateExtractionConfig,
                    onResetDefaults = viewModel::resetRankingDefaults,
                    onAddBoostedDomain = viewModel::boostDomain,
                    onRemoveBoostedDomain = viewModel::unboostDomain,
                    onAddBlockedDomain = viewModel::blockDomain,
                    onRemoveBlockedDomain = viewModel::unblockDomain,
                    modifier = Modifier.widthIn(max = 360.dp)
                )
            }

            if (isExpandedScreen) {
                // Canonical Supporting Pane Layout for Tablets / Foldables
                Row(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .width(340.dp)
                            .fillMaxHeight()
                    ) {
                        sidebarComposable(false)
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(modifier = Modifier.weight(1f)) {
                        MainSearchScaffold(
                            state = state,
                            ttsState = ttsState,
                            showTtsSheet = showTtsSheet,
                            lastCrashReport = lastCrashReport,
                            snackbarHostState = snackbarHostState,
                            showFiltersButton = false,
                            isExpandedScreen = true,
                            viewModel = viewModel,
                            onOpenBookmarks = { showBookmarks = true },
                            onOpenLinksAndFiles = { showLinksAndFiles = true },
                            onOpenOperators = { showOperatorsSheet = true },
                            onOpenFilters = {},
                            onOpenUrl = openSafeUrl,
                            onCopyUrl = copyUrlToClipboard,
                            onShareText = shareText
                        )
                    }
                }
            } else {
                // Mobile-first Drawer Layout
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerContainerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(0.88f)
                        ) {
                            sidebarComposable(true)
                        }
                    }
                ) {
                    MainSearchScaffold(
                        state = state,
                        ttsState = ttsState,
                        showTtsSheet = showTtsSheet,
                        lastCrashReport = lastCrashReport,
                        snackbarHostState = snackbarHostState,
                        showFiltersButton = true,
                        isExpandedScreen = false,
                        viewModel = viewModel,
                        onOpenBookmarks = { showBookmarks = true },
                        onOpenLinksAndFiles = { showLinksAndFiles = true },
                        onOpenOperators = { showOperatorsSheet = true },
                        onOpenFilters = { scope.launch { drawerState.open() } },
                        onOpenUrl = openSafeUrl,
                        onCopyUrl = copyUrlToClipboard,
                        onShareText = shareText
                    )
                }
            }

            if (showBookmarks) {
                BookmarksSheet(
                    bookmarks = state.bookmarks,
                    savedExtractions = state.savedExtractions,
                    topicMonitors = state.topicMonitors,
                    ftsMatchedExtractions = ftsMatchedExtractions,
                    onSearchExtractionsFts = viewModel::searchSavedExtractionsFts,
                    onDismiss = { showBookmarks = false },
                    onOpenUrl = openSafeUrl,
                    onCopyUrl = copyUrlToClipboard,
                    onShareText = shareText,
                    onRemoveBookmark = viewModel::removeBookmark,
                    onRemoveExtraction = viewModel::deleteSavedExtraction,
                    onRunMonitor = viewModel::runTopicMonitor,
                    onDeleteMonitor = viewModel::deleteTopicMonitor
                )
            }

            if (showOperatorsSheet) {
                OperatorBuilderSheet(
                    query = state.queryInput,
                    noiseShieldMode = state.settings.noiseShieldMode,
                    customProfiles = state.customOperatorProfiles,
                    onSaveProfile = viewModel::saveOperatorProfile,
                    onDeleteProfile = viewModel::deleteOperatorProfile,
                    onInsertToken = viewModel::appendOperatorToken,
                    onApplyPreset = viewModel::applyOperatorPreset,
                    onUpdateNoiseShield = viewModel::updateNoiseShieldMode,
                    onClearQuery = viewModel::clearQuery,
                    onRunSearch = { viewModel.executeSearch() },
                    onDismiss = { showOperatorsSheet = false }
                )
            }

            if (showLinksAndFiles) {
                LinksAndFilesSheet(
                    assets = state.discoveredAssets,
                    downloadStatusText = state.downloadProgressLabel,
                    isDownloading = state.isDownloadingFiles,
                    onDismiss = { showLinksAndFiles = false },
                    onDownloadSingle = { item ->
                        viewModel.downloadSingleAsset(
                            url = item.url,
                            suggestedName = item.fileName,
                            extensionHint = item.extension
                        )
                    },
                    onDownloadBundleZip = { items, label ->
                        viewModel.downloadAssetsBundleZip(items, label)
                    },
                    onPreviewItem = { item, filteredList ->
                        viewModel.openFilePreview(item, filteredList)
                    },
                    onOpenUrl = openSafeUrl,
                    onCopyText = copyUrlToClipboard,
                    onShareText = shareText
                )
            }

            val previewContent = state.filePreviewContent
            if (previewContent != null) {
                FilePreviewSheet(
                    content = previewContent,
                    currentIndex = state.filePreviewIndex,
                    totalCount = state.filePreviewTotal,
                    isDownloading = state.isDownloadingFiles,
                    onDismiss = viewModel::dismissFilePreview,
                    onPrev = if (state.filePreviewIndex > 0) {
                        { viewModel.stepFilePreview(-1) }
                    } else null,
                    onNext = if (state.filePreviewIndex < state.filePreviewTotal - 1) {
                        { viewModel.stepFilePreview(1) }
                    } else null,
                    onRetry = viewModel::retryFilePreview,
                    onDownload = { item ->
                        viewModel.downloadSingleAsset(
                            url = item.url,
                            suggestedName = item.fileName,
                            extensionHint = item.extension
                        )
                    },
                    onOpenUrl = openSafeUrl,
                    onCopyText = copyUrlToClipboard,
                    onShareText = shareText,
                    onListen = viewModel::openTtsForPreview
                )
            }

            val selectedImage = state.selectedImageResult
            if (selectedImage != null) {
                ImageLightboxDialog(
                    result = selectedImage,
                    isBookmarked = selectedImage.url in state.bookmarkedUrls,
                    onDismiss = { viewModel.openImageLightbox(null) },
                    onOpenUrl = openSafeUrl,
                    onCopyUrl = copyUrlToClipboard,
                    onToggleBookmark = { viewModel.toggleBookmark(selectedImage) },
                    onBlockDomain = { viewModel.blockDomain(selectedImage.rootDomain) }
                )
            }

            PageExtractionSheet(
                state = state.pageExtractionState,
                onDismiss = viewModel::dismissPageExtraction,
                onOpenUrl = openSafeUrl,
                onCopyText = { text ->
                    copyUrlToClipboard(text)
                    viewModel.showMessage("Copied extracted content to clipboard")
                },
                onSaveToLibrary = viewModel::savePageExtraction,
                onShareMarkdown = shareText,
                onSearchTerm = viewModel::refineWithExtractedTerm,
                onListen = viewModel::openTtsForPageExtraction
            )

            if (showTtsSheet) {
                TtsReaderSheet(
                    state = ttsState,
                    onDismiss = viewModel::dismissTtsSheet,
                    onPlay = viewModel::playTts,
                    onPause = viewModel::pauseTts,
                    onStop = viewModel::stopTts,
                    onStepChunk = viewModel::stepTtsChunk,
                    onJumpToChunk = viewModel::jumpToTtsChunk,
                    onSelectVoice = viewModel::selectTtsVoice,
                    onToggleShowAllVoices = viewModel::toggleTtsShowAllVoices,
                    onRateChange = viewModel::setTtsRate,
                    onPitchChange = viewModel::setTtsPitch,
                    onExportFormatChange = viewModel::setTtsExportFormat,
                    onSleepTimerChange = viewModel::setTtsSleepTimer,
                    onExportAudio = viewModel::exportTtsAudio,
                    onInstallVoices = viewModel::installTtsVoicePack,
                    onDismissError = viewModel::dismissTtsError
                )
            }
        }
    }
}

@Composable
private fun MainSearchScaffold(
    state: CleanSearchUiState,
    ttsState: com.example.search.audio.TtsUiState,
    showTtsSheet: Boolean,
    lastCrashReport: String?,
    snackbarHostState: SnackbarHostState,
    showFiltersButton: Boolean,
    isExpandedScreen: Boolean,
    viewModel: CleanSearchViewModel,
    onOpenBookmarks: () -> Unit,
    onOpenLinksAndFiles: () -> Unit,
    onOpenOperators: () -> Unit,
    onOpenFilters: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShareText: (String, String) -> Unit
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (ttsState.hasDocument && !showTtsSheet) {
                TtsMiniPlayerBar(
                    state = ttsState,
                    onExpand = viewModel::openTtsSheet,
                    onPlay = viewModel::playTts,
                    onPause = viewModel::pauseTts,
                    onClose = viewModel::closeTtsSession,
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 820.dp)
            ) {
                SearchHeader(
                    query = state.queryInput,
                    parsedQuery = state.parsedQuery,
                    mode = state.mode,
                    isDarkTheme = state.settings.isDarkTheme,
                    isDemoMode = state.isDemoMode,
                    bookmarkCount = state.bookmarks.size + state.savedExtractions.size + state.topicMonitors.size,
                    recentHistory = state.recentHistory,
                    showFiltersButton = showFiltersButton,
                    onQueryChange = viewModel::onQueryInputChange,
                    onClearQuery = viewModel::clearQuery,
                    onSubmitSearch = { viewModel.executeSearch() },
                    onSelectMode = viewModel::selectMode,
                    onLaunchDemo = { viewModel.runDemoSearch() },
                    onOpenBookmarks = onOpenBookmarks,
                    onOpenFilters = onOpenFilters,
                    onToggleTheme = viewModel::toggleDarkTheme,
                    onSelectHistory = { query -> viewModel.executeSearch(query) },
                    onClearHistory = viewModel::clearHistory,
                    detectedDirectUrl = state.detectedDirectUrl,
                    onFetchDirectUrl = { viewModel.executeSearch() },
                    onSearchUpstreamInstead = { viewModel.executeSearch(forceUpstream = true) },
                    onOpenOperators = onOpenOperators,
                    onRemoveOperator = viewModel::removeOperatorToken,
                    customOperatorProfiles = state.customOperatorProfiles
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Crash Recovery Diagnostics Banner (shown only after an unexpected previous crash)
                if (!lastCrashReport.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("crash_recovery_banner")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Recovered from a previous unexpected error.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    onCopyUrl(lastCrashReport)
                                    viewModel.showMessage("Copied crash diagnostics to clipboard")
                                },
                                modifier = Modifier.testTag("copy_crash_report_button")
                            ) {
                                Text("Copy Log", style = MaterialTheme.typography.labelMedium)
                            }
                            androidx.compose.material3.IconButton(
                                onClick = viewModel::dismissCrashReport,
                                modifier = Modifier.testTag("dismiss_crash_report_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss recovery notice",
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                // Demo Mode Indicator Banner
                if (state.isDemoMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Science,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.banner_demo_mode),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                // Direct URL Search Indicator Banner
                val activeDirect = state.activeDirectUrl
                if (activeDirect != null && !state.isDemoMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("direct_url_banner")
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Language,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Direct URL: ${TextAnalysis.extractHost(activeDirect).ifBlank { activeDirect }}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (state.isCrawlingSite) {
                                            "Crawling ${if (state.isInfiniteCrawlMode) "∞" else "1-hop"} · Depth ${state.crawlDepthReached} · ${state.crawlPagesFetched} pages · ${state.crawlQueueSize} queued"
                                        } else {
                                            activeDirect
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (state.isCrawlingSite) {
                                    OutlinedButton(
                                        onClick = viewModel::stopSiteCrawl,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("stop_crawl_button")
                                    ) {
                                        CircularProgressIndicator(
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.Filled.Stop,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = "Stop (${state.crawlPagesFetched})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { viewModel.crawlActiveDirectUrlSite(resume = false) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("crawl_direct_site_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Hub,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (state.isInfiniteCrawlMode) "Crawl ∞" else "Crawl Site",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    if (state.hasCrawlCheckpoint) {
                                        OutlinedButton(
                                            onClick = viewModel::resumeSavedCrawl,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier
                                                .height(34.dp)
                                                .testTag("resume_crawl_button")
                                        ) {
                                            Text(
                                                text = "Resume Crawl",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = viewModel::toggleInfiniteCrawlMode,
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("toggle_infinite_depth_button")
                                    ) {
                                        Text(
                                            text = if (state.isInfiniteCrawlMode) "Depth: ∞" else "Depth: 1",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = MonoFontFamily
                                        )
                                    }
                                }
                                if (state.cachedDirectPageExtraction != null) {
                                    OutlinedButton(
                                        onClick = viewModel::openCachedDirectPageExtraction,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("open_direct_page_reader_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Article,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Page Reader", style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            state.cachedDirectPageExtraction?.let { ext ->
                                                viewModel.openTtsForPageExtraction(ext, summaryOnly = false)
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("listen_direct_page_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Headphones,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Listen (AU)", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                if (state.discoveredAssets.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = onOpenLinksAndFiles,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("open_files_links_banner_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FolderZip,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = "Files & Links (${state.discoveredAssets.size})",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.executeSearch(forceUpstream = true) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(34.dp)
                                        .testTag("direct_banner_upstream_button")
                                ) {
                                    Text("Upstream", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                // Body Content
                when (val status = state.status) {
                    SearchStatus.Idle -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            EmptyObservatoryState(
                                instanceUrl = state.settings.instanceUrl,
                                onInsertOperator = viewModel::appendOperatorToken,
                                onLaunchDemo = { viewModel.runDemoSearch() },
                                onOpenSettings = onOpenFilters
                            )
                        }
                    }

                    SearchStatus.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = if (state.activeDirectUrl != null) {
                                        "Fetching URL & extracting readable content…"
                                    } else {
                                        "Querying search endpoint & computing BM25F + RRF…"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is SearchStatus.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "Unable to Fetch Results",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        text = status.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { viewModel.retryLastSearch() },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("error_retry_button")
                                        ) {
                                            Text("Retry")
                                        }
                                        OutlinedButton(
                                            onClick = { viewModel.runDemoSearch() },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Science, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Demo")
                                        }
                                        if (showFiltersButton) {
                                            OutlinedButton(
                                                onClick = onOpenFilters,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Filled.Tune, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Settings")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is SearchStatus.Success -> {
                        if (state.results.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SearchOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(44.dp)
                                    )
                                    Text(
                                        text = "No matching results",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = "All results may have been filtered out by your operators, filetype filter, or blocked domains.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else if (state.mode == SearchMode.IMAGES) {
                            val columns = if (isExpandedScreen) 3 else 2
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("image_results_grid")
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    StatsTelemetryRow(status = status)
                                }
                                itemsIndexed(
                                    items = state.results,
                                    key = { _, r -> r.id }
                                ) { idx, item ->
                                    ImageResultGridCard(
                                        rankIndex = idx + 1,
                                        result = item,
                                        isBookmarked = item.url in state.bookmarkedUrls,
                                        onPreview = { viewModel.openImageLightbox(item) },
                                        onToggleBookmark = { viewModel.toggleBookmark(item) },
                                        onBlockDomain = { viewModel.blockDomain(item.rootDomain) }
                                    )
                                }
                                if (!state.isDemoMode && state.activeDirectUrl == null) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        LoadMoreFooter(
                                            page = state.currentPage,
                                            isLoading = state.isLoadingMore,
                                            onLoadMore = viewModel::loadMorePage
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("results_list")
                            ) {
                                item(key = "stats_header") {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        StatsTelemetryRow(status = status)
                                        SortOrderBar(
                                            selected = state.sortOrder,
                                            onSelect = viewModel::setSortOrder
                                        )
                                        // TREC Evaluation Lab & Interactive Local Filter Strip
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            val currentShield = state.settings.noiseShieldMode
                                            val nextShield = when (currentShield) {
                                                NoiseShieldMode.OFF -> NoiseShieldMode.STRIP_SPONSORED
                                                NoiseShieldMode.STRIP_SPONSORED -> NoiseShieldMode.STRICT_SIGNAL
                                                NoiseShieldMode.STRICT_SIGNAL -> NoiseShieldMode.OFF
                                            }
                                            FilterChip(
                                                selected = currentShield != NoiseShieldMode.OFF,
                                                onClick = { viewModel.updateNoiseShieldMode(nextShield) },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Filled.Shield,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = "Shield: ${currentShield.shortLabel}",
                                                        style = MaterialTheme.typography.labelMedium
                                                    )
                                                },
                                                modifier = Modifier.testTag("noise_shield_cycle_chip")
                                            )

                                            FilterChip(
                                                selected = state.highMatchOnlyFilter,
                                                onClick = viewModel::toggleHighMatchOnly,
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Filled.FilterAlt,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = "CLARIT High Match",
                                                        style = MaterialTheme.typography.labelMedium
                                                    )
                                                },
                                                modifier = Modifier.testTag("filter_high_match_chip")
                                            )

                                            if (state.discoveredAssets.isNotEmpty()) {
                                                FilterChip(
                                                    selected = false,
                                                    onClick = onOpenLinksAndFiles,
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Filled.FolderZip,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = "Files & Links (${state.discoveredAssets.size})",
                                                            style = MaterialTheme.typography.labelMedium
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("open_files_links_chip")
                                                )
                                            }

                                            if (state.results.size >= 2) {
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                    modifier = Modifier.testTag("kendall_tau_pill")
                                                ) {
                                                    Text(
                                                        text = "τ=${String.format(Locale.US, "%.2f", state.rankComparison.kendallTau)} · ↑${state.rankComparison.movedUpCount} ↓${state.rankComparison.movedDownCount}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = MonoFontFamily,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                                    )
                                                }
                                            }

                                            if (state.positiveFeedbackIds.isNotEmpty() || state.negativeFeedbackIds.isNotEmpty()) {
                                                FilterChip(
                                                    selected = true,
                                                    onClick = viewModel::clearRelevanceFeedback,
                                                    trailingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Filled.Close,
                                                            contentDescription = "Clear Rocchio feedback",
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = "Rocchio 👍${state.positiveFeedbackIds.size} 👎${state.negativeFeedbackIds.size}",
                                                            style = MaterialTheme.typography.labelMedium
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("clear_feedback_chip")
                                                )
                                            }

                                            val conceptLabel = state.localConceptFilterLabel
                                            if (conceptLabel != null) {
                                                FilterChip(
                                                    selected = true,
                                                    onClick = viewModel::clearLocalConceptFilter,
                                                    trailingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Filled.Close,
                                                            contentDescription = "Clear concept filter",
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = "Concept: $conceptLabel",
                                                            style = MaterialTheme.typography.labelMedium
                                                        )
                                                    },
                                                    modifier = Modifier.testTag("clear_concept_filter_chip")
                                                )
                                            }
                                        }
                                    }
                                }
                                item(key = "corpus_extraction") {
                                    CorpusExtractionPanel(
                                        extraction = state.corpusExtraction,
                                        isExpanded = state.isExtractionPanelExpanded,
                                        selectedClusterId = state.selectedClusterId,
                                        onToggleExpanded = viewModel::toggleExtractionPanel,
                                        onRefineTerm = viewModel::refineWithExtractedTerm,
                                        onSelectCluster = viewModel::selectTopicCluster,
                                        onCopySummary = { summary ->
                                            onCopyUrl(summary)
                                            viewModel.showMessage("Copied LexRank summary to clipboard")
                                        },
                                        onExportBrief = {
                                            onCopyUrl(viewModel.buildResearchBriefMarkdown())
                                            viewModel.showMessage("Exported Markdown Research Brief to clipboard")
                                        },
                                        onSaveBrief = viewModel::saveCurrentResearchBrief,
                                        onShareBrief = {
                                            onShareText(
                                                "CleanSearch Brief: ${state.activeQuery}",
                                                viewModel.buildResearchBriefMarkdown()
                                            )
                                        },
                                        onApplyShortQuery = { shortQuery ->
                                            viewModel.executeSearch(shortQuery)
                                        },
                                        onFilterLocalConcept = viewModel::filterByLocalConcept,
                                        activeConceptFilter = state.localConceptFilterLabel,
                                        onSaveTopicMonitor = viewModel::saveCurrentAsTopicMonitor
                                    )
                                }
                                item(key = "ranking_charts") {
                                    RankingChartsPanel(
                                        results = state.results,
                                        noiseSummary = state.noiseSummary,
                                        onExportHtmlDossier = viewModel::exportHtmlDossier,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                    )
                                }
                                itemsIndexed(
                                    items = state.results,
                                    key = { _, r -> r.id }
                                ) { idx, item ->
                                    WebDocumentResultCard(
                                        rankIndex = idx + 1,
                                        result = item,
                                        queryTerms = state.parsedQuery.terms,
                                        isBookmarked = item.url in state.bookmarkedUrls,
                                        isDomainBoosted = item.rootDomain in state.boostedDomainSet,
                                        isBreakdownExpanded = item.id in state.expandedScoreIds,
                                        onOpenUrl = onOpenUrl,
                                        onCopyUrl = onCopyUrl,
                                        onShareResult = {
                                            onShareText(item.title, "${item.title}\n${item.url}")
                                        },
                                        onExtractPage = { viewModel.extractPageContent(item) },
                                        onToggleBookmark = { viewModel.toggleBookmark(item) },
                                        onToggleBoostDomain = { viewModel.toggleBoostDomain(item.rootDomain) },
                                        onBlockDomain = { viewModel.blockDomain(item.rootDomain) },
                                        onToggleBreakdown = { viewModel.toggleScoreBreakdown(item.id) },
                                        thumbnailStrip = state.corpusExtraction.trec7Insights.documentThumbnails[item.id],
                                        isPositiveFeedback = item.id in state.positiveFeedbackIds,
                                        isNegativeFeedback = item.id in state.negativeFeedbackIds,
                                        onTogglePositiveFeedback = { viewModel.togglePositiveFeedback(item.id) },
                                        onToggleNegativeFeedback = { viewModel.toggleNegativeFeedback(item.id) },
                                        onDownloadResult = {
                                            viewModel.downloadSingleAsset(
                                                url = item.url,
                                                extensionHint = item.fileExtension
                                            )
                                        },
                                        onPreviewResult = {
                                            viewModel.openResultPreview(item)
                                        },
                                        onListenResult = {
                                            viewModel.openTtsForResult(item)
                                        }
                                    )
                                }
                                if (!state.isDemoMode && state.activeDirectUrl == null) {
                                    item(key = "load_more_footer") {
                                        LoadMoreFooter(
                                            page = state.currentPage,
                                            isLoading = state.isLoadingMore,
                                            onLoadMore = viewModel::loadMorePage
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

@Composable
private fun SortOrderBar(
    selected: SortOrder,
    onSelect: (SortOrder) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Sort,
            contentDescription = "Sort order",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        SortOrder.entries.forEach { order ->
            FilterChip(
                selected = selected == order,
                onClick = { onSelect(order) },
                label = { Text(order.label, style = MaterialTheme.typography.labelMedium) },
                modifier = Modifier.testTag("sort_${order.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun StatsTelemetryRow(status: SearchStatus.Success) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val mergedText = if (status.mergedDuplicates > 0) {
                " · ${status.mergedDuplicates} deduped"
            } else {
                ""
            }
            val noiseText = if (status.noiseFilteredCount > 0) {
                " · ${status.noiseFilteredCount} noise cut"
            } else {
                ""
            }
            Text(
                text = "${status.rankedCount} ranked (from ${status.rawCount}$mergedText$noiseText) · ${status.latencyMs}ms",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Tap score to inspect",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (status.usedFallback && status.endpointUsed.isNotBlank()) {
            Text(
                text = "Failover active → ${status.endpointUsed} (${status.failedEndpoints.size} primary failed)",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun LoadMoreFooter(
    page: Int,
    isLoading: Boolean,
    onLoadMore: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        OutlinedButton(
            onClick = onLoadMore,
            enabled = !isLoading,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("load_more_button")
        ) {
            if (isLoading) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Loading page ${page + 1}…")
            } else {
                Text("${stringResource(R.string.action_load_more)} (Page ${page + 1})")
            }
        }
    }
}
