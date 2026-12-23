package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.WrapText
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil.compose.SubcomposeAsyncImage
import com.example.search.data.CsvTableData
import com.example.search.data.FilePreviewContent
import com.example.search.data.FilePreviewMeta
import com.example.search.data.FilePreviewService
import com.example.search.data.PdfPageRenderer
import com.example.search.data.RenderedPdfPage
import com.example.search.data.network.ProxyHttpClientFactory
import com.example.search.engine.FileLinkItem
import com.example.ui.theme.MonoFontFamily
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePreviewSheet(
    content: FilePreviewContent,
    currentIndex: Int,
    totalCount: Int,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onPrev: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onRetry: () -> Unit,
    onDownload: (FileLinkItem) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onShareText: (String, String) -> Unit,
    onListen: ((FilePreviewContent) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val item = content.item
    val (badgeBg, badgeFg) = categoryBadgeColors(item.category)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("file_preview_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // Top bar: Badge, File name, Prev/Next gallery stepper, Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = ".${item.extension.uppercase(Locale.ROOT)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.domain.ifBlank { item.url },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (totalCount > 1) {
                    IconButton(
                        onClick = { onPrev?.invoke() },
                        enabled = onPrev != null,
                        modifier = Modifier.testTag("preview_prev_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Previous file"
                        )
                    }
                    Text(
                        text = "${currentIndex + 1}/$totalCount",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    IconButton(
                        onClick = { onNext?.invoke() },
                        enabled = onNext != null,
                        modifier = Modifier.testTag("preview_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Next file"
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_file_preview_sheet")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close file preview"
                    )
                }
            }

            // Metadata Telemetry Strip
            val meta = when (content) {
                is FilePreviewContent.Image -> content.meta
                is FilePreviewContent.CodeOrText -> content.meta
                is FilePreviewContent.HtmlDocument -> content.meta
                is FilePreviewContent.BinaryMeta -> content.meta
                is FilePreviewContent.Error -> content.meta
                is FilePreviewContent.Loading -> null
            }
            if (meta != null) {
                Spacer(Modifier.height(6.dp))
                MetadataChipStrip(meta = meta, content = content)
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))

            // Main Content Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (content) {
                    is FilePreviewContent.Loading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Loading preview for ${item.fileName}…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    is FilePreviewContent.Image -> {
                        ImagePreviewBody(
                            content = content,
                            onCopyText = onCopyText
                        )
                    }

                    is FilePreviewContent.CodeOrText -> {
                        CodeOrTextPreviewBody(content = content)
                    }

                    is FilePreviewContent.HtmlDocument -> {
                        HtmlPreviewBody(content = content)
                    }

                    is FilePreviewContent.BinaryMeta -> {
                        BinaryPreviewBody(content = content)
                    }

                    is FilePreviewContent.Error -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Preview Unavailable",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = content.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onRetry,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("retry_preview_button")
                            ) {
                                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))

            // Bottom Action Bar
            val copyableBody: String? = when (content) {
                is FilePreviewContent.CodeOrText -> content.formattedJson ?: content.rawText
                is FilePreviewContent.HtmlDocument -> content.sourceText
                is FilePreviewContent.Image -> content.svgSource
                else -> null
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { onDownload(item) },
                    enabled = !isDownloading,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("preview_download_button")
                ) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save File", style = MaterialTheme.typography.labelMedium)
                }

                val canListen = when (content) {
                    is FilePreviewContent.HtmlDocument -> true
                    is FilePreviewContent.CodeOrText -> true
                    is FilePreviewContent.BinaryMeta ->
                        content.item.extension.equals("pdf", ignoreCase = true) ||
                            content.meta.mimeType.contains("pdf", ignoreCase = true)
                    else -> false
                }
                if (onListen != null && canListen) {
                    OutlinedButton(
                        onClick = { onListen(content) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("preview_listen_button")
                    ) {
                        Icon(Icons.Filled.Headphones, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        val isPdf = content is FilePreviewContent.BinaryMeta
                        Text(if (isPdf) "Read PDF Aloud" else "Listen", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (!copyableBody.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { onCopyText(copyableBody) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("preview_copy_content_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Copy Text", style = MaterialTheme.typography.labelMedium)
                    }
                }

                OutlinedButton(
                    onClick = { onCopyText(item.url) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("preview_copy_url_button")
                ) {
                    Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Copy URL", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = { onShareText(item.fileName, item.url) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("preview_share_button")
                ) {
                    Icon(Icons.Filled.Share, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Share", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = { onOpenUrl(item.url) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("preview_open_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Open", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun MetadataChipStrip(meta: FilePreviewMeta, content: FilePreviewContent) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        meta.statusCode?.let { code ->
            InfoPill("HTTP $code")
        }
        InfoPill(meta.mimeType)
        meta.contentLengthBytes?.let { len ->
            InfoPill(FilePreviewService.formatFileSize(len))
        }
        meta.magicSignature?.let { sig ->
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer
            ) {
                Text(
                    text = sig,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        when (content) {
            is FilePreviewContent.CodeOrText -> {
                InfoPill(content.languageLabel)
                InfoPill("${content.lineCount} lines")
                if (content.isTruncated) InfoPill("First 384 KB")
            }
            is FilePreviewContent.HtmlDocument -> {
                InfoPill("${content.lineCount} lines")
                if (content.isTruncated) InfoPill("First 384 KB")
            }
            else -> Unit
        }
        meta.lastModified?.take(22)?.let { mod ->
            InfoPill(mod)
        }
    }
}

@Composable
private fun InfoPill(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ImagePreviewBody(
    content: FilePreviewContent.Image,
    onCopyText: (String) -> Unit
) {
    var scale by remember(content.item.url) { mutableFloatStateOf(1f) }
    var offset by remember(content.item.url) { mutableStateOf(Offset.Zero) }
    var backdropMode by remember { mutableIntStateOf(0) } // 0 = SurfaceVariant, 1 = Dark, 2 = White
    var showSvgSource by remember(content.item.url) { mutableStateOf(false) }

    val bgColor = when (backdropMode) {
        1 -> Color.Black
        2 -> Color.White
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = backdropMode != 0,
                onClick = { backdropMode = (backdropMode + 1) % 3 },
                leadingIcon = {
                    Icon(Icons.Filled.Contrast, null, modifier = Modifier.size(15.dp))
                },
                label = {
                    val label = when (backdropMode) {
                        1 -> "Backdrop: Dark"
                        2 -> "Backdrop: Light"
                        else -> "Backdrop: Auto"
                    }
                    Text(label, style = MaterialTheme.typography.labelSmall)
                },
                modifier = Modifier.testTag("preview_backdrop_toggle")
            )
            FilterChip(
                selected = scale > 1.05f,
                onClick = {
                    scale = 1f
                    offset = Offset.Zero
                },
                leadingIcon = {
                    Icon(Icons.Filled.ZoomOutMap, null, modifier = Modifier.size(15.dp))
                },
                label = {
                    Text(
                        text = String.format(Locale.US, "Zoom %.1f×", scale),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily
                    )
                },
                modifier = Modifier.testTag("preview_zoom_reset")
            )
            if (content.isSvg && !content.svgSource.isNullOrBlank()) {
                FilterChip(
                    selected = showSvgSource,
                    onClick = { showSvgSource = !showSvgSource },
                    leadingIcon = {
                        Icon(Icons.Filled.Code, null, modifier = Modifier.size(15.dp))
                    },
                    label = { Text(if (showSvgSource) "Visual" else "SVG Source", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("preview_svg_source_toggle")
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        if (showSvgSource && !content.svgSource.isNullOrBlank()) {
            CodeViewerPane(
                text = content.svgSource,
                language = "SVG",
                modifier = Modifier.weight(1f)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bgColor)
                    .pointerInput(content.item.url) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(content.item.url) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1f) {
                                Offset(
                                    x = (offset.x + pan.x).coerceIn(-1200f, 1200f),
                                    y = (offset.y + pan.y).coerceIn(-1200f, 1200f)
                                )
                            } else {
                                Offset.Zero
                            }
                        }
                    }
                    .testTag("preview_image_canvas"),
                contentAlignment = Alignment.Center
            ) {
                SubcomposeAsyncImage(
                    model = content.item.url,
                    contentDescription = content.item.fileName,
                    contentScale = ContentScale.Fit,
                    loading = {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    },
                    error = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BrokenImage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = if (content.isSvg) {
                                    "Vector SVG preview unavailable — switch to SVG Source above."
                                } else {
                                    "Could not render image preview."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (content.isSvg && !content.svgSource.isNullOrBlank()) {
                                OutlinedButton(onClick = { onCopyText(content.svgSource) }) {
                                    Text("Copy SVG Markup")
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Pinch to zoom (1×–5×), drag to pan, double-tap to zoom.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CodeOrTextPreviewBody(content: FilePreviewContent.CodeOrText) {
    var usePrettyJson by remember(content.item.url) { mutableStateOf(content.formattedJson != null) }
    var useCsvTable by remember(content.item.url) { mutableStateOf(content.csvTable != null) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (content.formattedJson != null || content.csvTable != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (content.formattedJson != null) {
                    FilterChip(
                        selected = usePrettyJson,
                        onClick = { usePrettyJson = !usePrettyJson },
                        leadingIcon = { Icon(Icons.Filled.Code, null, modifier = Modifier.size(15.dp)) },
                        label = { Text(if (usePrettyJson) "Pretty JSON" else "Raw JSON", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("preview_pretty_json_toggle")
                    )
                }
                if (content.csvTable != null) {
                    FilterChip(
                        selected = useCsvTable,
                        onClick = { useCsvTable = !useCsvTable },
                        leadingIcon = { Icon(Icons.Filled.GridOn, null, modifier = Modifier.size(15.dp)) },
                        label = { Text(if (useCsvTable) "Table (${content.csvTable.totalRowsApprox} rows)" else "Raw CSV", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("preview_csv_table_toggle")
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        if (useCsvTable && content.csvTable != null) {
            CsvTablePreviewPane(
                table = content.csvTable,
                modifier = Modifier.weight(1f)
            )
        } else {
            val shownText = if (usePrettyJson && content.formattedJson != null) content.formattedJson else content.rawText
            CodeViewerPane(
                text = shownText,
                language = content.languageLabel,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun HtmlPreviewBody(content: FilePreviewContent.HtmlDocument) {
    var showSource by remember(content.item.url) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !showSource,
                onClick = { showSource = false },
                leadingIcon = { Icon(Icons.Filled.Description, null, modifier = Modifier.size(15.dp)) },
                label = { Text("Reader View", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("preview_html_reader_chip")
            )
            FilterChip(
                selected = showSource,
                onClick = { showSource = true },
                leadingIcon = { Icon(Icons.Filled.Code, null, modifier = Modifier.size(15.dp)) },
                label = { Text("HTML Source", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.testTag("preview_html_source_chip")
            )
        }
        Spacer(Modifier.height(8.dp))

        if (showSource) {
            CodeViewerPane(
                text = content.sourceText,
                language = "HTML",
                modifier = Modifier.weight(1f)
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = content.extractedTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (content.headings.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "OUTLINE",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                            content.headings.take(10).forEach { h ->
                                Text(
                                    text = "• $h",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                SelectionContainer {
                    Text(
                        text = content.extractedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Safe static preview — remote scripts are never executed.",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CodeViewerPane(
    text: String,
    language: String,
    modifier: Modifier = Modifier
) {
    var findQuery by remember(text) { mutableStateOf("") }
    var wordWrap by remember { mutableStateOf(true) }
    val lines = remember(text) { text.lines().take(1200) }
    val truncatedLines = remember(text) { text.count { it == '\n' } + 1 > 1200 }

    val matchCount = remember(lines, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) 0 else lines.sumOf { line -> countOccurrences(line, q) }
    }

    val kwColor = MaterialTheme.colorScheme.primary
    val strColor = MaterialTheme.colorScheme.tertiary
    val commentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val matchBg = MaterialTheme.colorScheme.secondaryContainer
    val matchFg = MaterialTheme.colorScheme.onSecondaryContainer

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = findQuery,
                onValueChange = { findQuery = it },
                placeholder = { Text("Find in file…", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Filled.Search, null, modifier = Modifier.size(16.dp)) },
                trailingIcon = {
                    if (findQuery.isNotEmpty()) {
                        Text(
                            text = "$matchCount",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("preview_find_input")
            )
            IconButton(
                onClick = { wordWrap = !wordWrap },
                modifier = Modifier.testTag("preview_word_wrap_toggle")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.WrapText,
                    contentDescription = if (wordWrap) "Disable word wrap" else "Enable word wrap",
                    tint = if (wordWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        val hScroll = rememberScrollState()
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .let { if (!wordWrap) it.horizontalScroll(hScroll) else it },
                contentPadding = PaddingValues(10.dp)
            ) {
                itemsIndexed(lines) { idx, line ->
                    val highlighted = remember(line, findQuery, language, kwColor, strColor, commentColor, matchBg, matchFg) {
                        highlightLine(
                            line = line,
                            findQuery = findQuery.trim(),
                            language = language,
                            keywordColor = kwColor,
                            stringColor = strColor,
                            commentColor = commentColor,
                            matchBg = matchBg,
                            matchFg = matchFg
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = String.format(Locale.US, "%4d ", idx + 1),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                        SelectionContainer {
                            Text(
                                text = highlighted,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface,
                                softWrap = wordWrap
                            )
                        }
                    }
                }
                if (truncatedLines) {
                    item {
                        Text(
                            text = "… Preview capped at first 1,200 lines. Save file to view full contents.",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CsvTablePreviewPane(
    table: CsvTableData,
    modifier: Modifier = Modifier
) {
    val hScroll = rememberScrollState()
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(hScroll),
            contentPadding = PaddingValues(8.dp)
        ) {
            item {
                Row(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                        .padding(vertical = 6.dp)
                ) {
                    table.headers.forEach { header ->
                        Text(
                            text = header.ifBlank { "—" },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(min = 90.dp, max = 180.dp)
                                .padding(horizontal = 8.dp)
                        )
                    }
                }
            }
            itemsIndexed(table.rows) { rowIdx, row ->
                Row(
                    modifier = Modifier
                        .background(
                            if (rowIdx % 2 == 0) Color.Transparent
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                        .padding(vertical = 5.dp)
                ) {
                    row.forEach { cell ->
                        Text(
                            text = cell,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(min = 90.dp, max = 180.dp)
                                .padding(horizontal = 8.dp)
                        )
                    }
                }
            }
            if (table.totalRowsApprox > table.rows.size) {
                item {
                    Text(
                        text = "Showing first ${table.rows.size} of ~${table.totalRowsApprox} rows. Save file for full dataset.",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BinaryPreviewBody(content: FilePreviewContent.BinaryMeta) {
    val isPdf = content.item.extension.equals("pdf", ignoreCase = true) ||
        content.meta.mimeType.contains("pdf", ignoreCase = true)
    var showPdfPages by remember(content.item.url) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isPdf) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !showPdfPages,
                    onClick = { showPdfPages = false },
                    label = { Text("Metadata", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("preview_pdf_meta_chip")
                )
                FilterChip(
                    selected = showPdfPages,
                    onClick = { showPdfPages = true },
                    leadingIcon = { Icon(Icons.Filled.Description, null, modifier = Modifier.size(15.dp)) },
                    label = { Text("View Pages (Scanned PDF)", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("preview_pdf_pages_chip")
                )
            }
        }

        if (isPdf && showPdfPages) {
            PdfVisualPageViewer(
                pdfUrl = content.item.url,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
            return@Column
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = content.kindLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isPdf) {
                            "${content.hintText} Use \"View Pages\" above for scanned or image-only PDFs."
                        } else {
                            content.hintText
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    MetaKeyValue("URL", content.meta.url)
                    MetaKeyValue("MIME Type", content.meta.mimeType)
                    MetaKeyValue("Size", FilePreviewService.formatFileSize(content.meta.contentLengthBytes))
                    content.meta.magicSignature?.let { MetaKeyValue("Signature", it) }
                    content.meta.statusCode?.let { MetaKeyValue("HTTP Status", it.toString()) }
                    content.meta.eTag?.let { MetaKeyValue("ETag", it) }
                    content.meta.lastModified?.let { MetaKeyValue("Last Modified", it) }
                }
            }

            if (!content.hexHeader.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "HEX HEADER SIGNATURE (FIRST 48 BYTES)",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(6.dp))
                        SelectionContainer {
                            Text(
                                text = content.hexHeader,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfVisualPageViewer(
    pdfUrl: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember {
        PdfPageRenderer(ProxyHttpClientFactory.buildClient(connectTimeoutSeconds = 15L, readTimeoutSeconds = 25L))
    }
    var tempFile by remember(pdfUrl) { mutableStateOf<File?>(null) }
    var pageIndex by remember(pdfUrl) { mutableIntStateOf(0) }
    var rendered by remember(pdfUrl) { mutableStateOf<RenderedPdfPage?>(null) }
    var isLoading by remember(pdfUrl) { mutableStateOf(true) }
    var errorMsg by remember(pdfUrl) { mutableStateOf<String?>(null) }
    var scale by remember(pdfUrl) { mutableFloatStateOf(1f) }

    DisposableEffect(pdfUrl) {
        onDispose {
            tempFile?.let { runCatching { it.delete() } }
            rendered?.bitmap?.let { if (!it.isRecycled) runCatching { it.recycle() } }
        }
    }

    LaunchedEffect(pdfUrl) {
        isLoading = true
        errorMsg = null
        val dl = renderer.downloadPdfToTempFile(context, pdfUrl)
        dl.onSuccess { file ->
            tempFile = file
            val firstPage = renderer.renderPage(file, 0)
            firstPage.onSuccess { rendered = it }
                .onFailure { errorMsg = it.message ?: "Unable to render PDF page." }
        }.onFailure {
            errorMsg = it.message ?: "Unable to download PDF for preview."
        }
        isLoading = false
    }

    LaunchedEffect(tempFile, pageIndex) {
        val file = tempFile ?: return@LaunchedEffect
        if (rendered?.pageIndex == pageIndex) return@LaunchedEffect
        isLoading = true
        errorMsg = null
        renderer.renderPage(file, pageIndex)
            .onSuccess { newPage ->
                rendered?.bitmap?.let { old -> if (!old.isRecycled) runCatching { old.recycle() } }
                rendered = newPage
                scale = 1f
            }
            .onFailure { errorMsg = it.message ?: "Unable to render page ${pageIndex + 1}." }
        isLoading = false
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val pageCount = rendered?.pageCount ?: 0
        if (pageCount > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { if (pageIndex > 0) pageIndex-- },
                    enabled = pageIndex > 0 && !isLoading,
                    modifier = Modifier.testTag("pdf_prev_page_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Previous PDF page")
                }
                Text(
                    text = "Page ${pageIndex + 1} of $pageCount (pinch to zoom)",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily
                )
                IconButton(
                    onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                    enabled = pageIndex < pageCount - 1 && !isLoading,
                    modifier = Modifier.testTag("pdf_next_page_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next PDF page")
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .pointerInput(pdfUrl, pageIndex) {
                    detectTransformGestures { _, _, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 4f)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator()
                errorMsg != null -> Text(
                    text = errorMsg.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp)
                )
                rendered != null -> Image(
                    bitmap = rendered!!.bitmap.asImageBitmap(),
                    contentDescription = "PDF page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                )
            }
        }
    }
}

@Composable
private fun MetaKeyValue(key: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$key: ",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(104.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private val KEYWORD_REGEX = Regex(
    """\b(function|const|let|var|return|import|export|from|class|if|else|for|while|switch|case|async|await|try|catch|true|false|null|undefined|fun|val|package|public|private|static|void|def|select|where|insert|update|delete)\b"""
)
private val STRING_REGEX = Regex("""(["'])(?:\\.|(?!\1).)*\1""")
private val TAG_REGEX = Regex("""</?[a-zA-Z][a-zA-Z0-9:-]*\b[^>]*>""")

private fun highlightLine(
    line: String,
    findQuery: String,
    language: String,
    keywordColor: Color,
    stringColor: Color,
    commentColor: Color,
    matchBg: Color,
    matchFg: Color
): AnnotatedString = buildAnnotatedString {
    append(line)
    val trimmed = line.trimStart()
    val isComment = trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*") || trimmed.startsWith("<!--") ||
        (language == "Python" && trimmed.startsWith("#"))
    if (isComment) {
        addStyle(SpanStyle(color = commentColor), 0, line.length)
    } else {
        if (language == "HTML" || language == "XML / Feed" || language == "SVG") {
            for (m in TAG_REGEX.findAll(line)) {
                addStyle(SpanStyle(color = keywordColor), m.range.first, m.range.last + 1)
            }
        } else {
            for (m in KEYWORD_REGEX.findAll(line)) {
                addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
            }
        }
        for (m in STRING_REGEX.findAll(line)) {
            addStyle(SpanStyle(color = stringColor), m.range.first, m.range.last + 1)
        }
    }
    if (findQuery.isNotEmpty()) {
        val lowerLine = line.lowercase(Locale.ROOT)
        val lowerQ = findQuery.lowercase(Locale.ROOT)
        var start = 0
        while (start < lowerLine.length) {
            val found = lowerLine.indexOf(lowerQ, start)
            if (found < 0) break
            addStyle(
                SpanStyle(background = matchBg, color = matchFg, fontWeight = FontWeight.Bold),
                found,
                found + lowerQ.length
            )
            start = found + lowerQ.length
        }
    }
}

private fun countOccurrences(haystack: String, needle: String): Int {
    val lowerH = haystack.lowercase(Locale.ROOT)
    val lowerN = needle.lowercase(Locale.ROOT)
    var count = 0
    var idx = 0
    while (idx < lowerH.length) {
        val f = lowerH.indexOf(lowerN, idx)
        if (f < 0) break
        count++
        idx = f + lowerN.length
    }
    return count
}
