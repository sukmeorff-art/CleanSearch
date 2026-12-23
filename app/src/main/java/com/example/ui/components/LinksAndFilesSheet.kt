package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.example.search.engine.FileCatalog
import com.example.search.engine.FileCategory
import com.example.search.engine.FileLinkItem
import com.example.search.engine.FileSortOrder
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinksAndFilesSheet(
    assets: List<FileLinkItem>,
    downloadStatusText: String?,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onDownloadSingle: (FileLinkItem) -> Unit,
    onDownloadBundleZip: (List<FileLinkItem>, String) -> Unit,
    onPreviewItem: (FileLinkItem, List<FileLinkItem>) -> Unit = { _, _ -> },
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onShareText: (String, String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filterQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(FileCategory.ALL) }
    var selectedSort by remember { mutableStateOf(FileSortOrder.CATEGORY) }
    var isGalleryMode by remember { mutableStateOf(false) }

    val categoryCounts = remember(assets) {
        val counts = mutableMapOf<FileCategory, Int>()
        counts[FileCategory.ALL] = assets.size
        for (item in assets) {
            counts[item.category] = (counts[item.category] ?: 0) + 1
        }
        counts
    }

    val filteredAndSorted = remember(assets, filterQuery, selectedCategory, selectedSort) {
        val q = filterQuery.trim().lowercase(Locale.ROOT)
        val filtered = assets.filter { item ->
            val catOk = selectedCategory == FileCategory.ALL || item.category == selectedCategory
            val qOk = q.isEmpty() ||
                item.fileName.lowercase(Locale.ROOT).contains(q) ||
                item.extension.lowercase(Locale.ROOT).contains(q) ||
                item.url.lowercase(Locale.ROOT).contains(q) ||
                item.domain.lowercase(Locale.ROOT).contains(q) ||
                item.anchorText.lowercase(Locale.ROOT).contains(q) ||
                item.sourceTag.lowercase(Locale.ROOT).contains(q)
            catOk && qOk
        }
        FileCatalog.sortItems(filtered, selectedSort)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("links_and_files_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Links & Web Files",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${filteredAndSorted.size} of ${assets.size} resources · HTML, JS, CSS, Data, Docs, Media, Archives",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { isGalleryMode = !isGalleryMode },
                    modifier = Modifier.testTag("toggle_gallery_mode_button")
                ) {
                    Icon(
                        imageVector = if (isGalleryMode) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                        contentDescription = if (isGalleryMode) "Switch to list view" else "Switch to gallery grid",
                        tint = if (isGalleryMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_links_files_sheet")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close Links and Files"
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Filter text field
            OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = {
                    Text(
                        text = "Filter by name, .js, .css, .html, domain, or tag…",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (filterQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { filterQuery = "" },
                            modifier = Modifier.testTag("clear_files_filter_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear filter",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("files_filter_input")
            )

            Spacer(Modifier.height(8.dp))

            // Category Filter Chips with live counts
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FileCategory.entries.forEach { cat ->
                    val count = categoryCounts[cat] ?: 0
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = {
                            Text(
                                text = "${cat.label} ($count)",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("file_cat_${cat.name.lowercase(Locale.ROOT)}")
                    )
                }
            }

            // Sort Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Sort,
                    contentDescription = "Sort files",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                FileSortOrder.entries.forEach { order ->
                    FilterChip(
                        selected = selectedSort == order,
                        onClick = { selectedSort = order },
                        label = {
                            Text(
                                text = order.label,
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        modifier = Modifier.testTag("file_sort_${order.name.lowercase(Locale.ROOT)}")
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Bulk Action Row: Download ZIP, Copy URLs, Export CSV
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        val label = selectedCategory.label.lowercase(Locale.ROOT)
                        onDownloadBundleZip(filteredAndSorted, label)
                    },
                    enabled = filteredAndSorted.isNotEmpty() && !isDownloading,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("download_zip_bundle_button")
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.FolderZip,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    val cappedCount = filteredAndSorted.size.coerceAtMost(80)
                    Text(
                        text = if (isDownloading && !downloadStatusText.isNullOrBlank()) {
                            downloadStatusText
                        } else {
                            "Download ZIP ($cappedCount)"
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                OutlinedButton(
                    onClick = {
                        val urls = filteredAndSorted.joinToString("\n") { it.url }
                        onCopyText(urls)
                    },
                    enabled = filteredAndSorted.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("copy_all_urls_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("Copy URLs", style = MaterialTheme.typography.labelMedium)
                }

                OutlinedButton(
                    onClick = {
                        val csv = FileCatalog.toCsv(filteredAndSorted)
                        onShareText("CleanSearch Files CSV (${filteredAndSorted.size} items)", csv)
                    },
                    enabled = filteredAndSorted.isNotEmpty(),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("export_files_csv_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("Export CSV", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (!downloadStatusText.isNullOrBlank() && !isDownloading) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = downloadStatusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (filteredAndSorted.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Archive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "No matching links or files",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Fetch any URL directly or adjust your category filter to inspect HTML, JS, CSS, docs, media, and archives.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (isGalleryMode) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("links_files_gallery"),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    gridItemsIndexed(
                        items = filteredAndSorted,
                        key = { idx, item -> "${item.url}_g_$idx" }
                    ) { idx, item ->
                        FileAssetGalleryCard(
                            index = idx,
                            item = item,
                            isDownloading = isDownloading,
                            onPreview = { onPreviewItem(item, filteredAndSorted) },
                            onDownload = { onDownloadSingle(item) }
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("links_files_list"),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = filteredAndSorted,
                        key = { idx, item -> "${item.url}_$idx" }
                    ) { idx, item ->
                        FileAssetRowCard(
                            index = idx,
                            item = item,
                            isDownloading = isDownloading,
                            onPreview = { onPreviewItem(item, filteredAndSorted) },
                            onDownload = { onDownloadSingle(item) },
                            onCopy = { onCopyText(item.url) },
                            onOpen = { onOpenUrl(item.url) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileAssetGalleryCard(
    index: Int,
    item: FileLinkItem,
    isDownloading: Boolean,
    onPreview: () -> Unit,
    onDownload: () -> Unit
) {
    val (badgeBg, badgeFg) = categoryBadgeColors(item.category)
    val isPreviewableImg = item.extension.lowercase(Locale.ROOT) in setOf(
        "png", "jpg", "jpeg", "webp", "gif", "ico", "avif", "bmp"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPreview)
            .testTag("file_gallery_card_$index")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                    .background(badgeBg.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                if (isPreviewableImg) {
                    SubcomposeAsyncImage(
                        model = item.url,
                        contentDescription = item.fileName,
                        contentScale = ContentScale.Crop,
                        loading = {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        },
                        error = {
                            Icon(
                                imageVector = Icons.Filled.BrokenImage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = when (item.category) {
                                FileCategory.SCRIPT_JS, FileCategory.STYLE_CSS, FileCategory.DATA_CONFIG -> Icons.Filled.Code
                                FileCategory.ARCHIVE -> Icons.Filled.Archive
                                else -> Icons.Filled.Description
                            },
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = ".${item.extension.uppercase(Locale.ROOT)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = badgeBg,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = ".${item.extension.uppercase(Locale.ROOT)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, top = 4.dp, bottom = 4.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.domain,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDownload,
                    enabled = !isDownloading,
                    modifier = Modifier.testTag("gallery_download_$index")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = "Download ${item.fileName}",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun FileAssetRowCard(
    index: Int,
    item: FileLinkItem,
    isDownloading: Boolean,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onCopy: () -> Unit,
    onOpen: () -> Unit
) {
    val (badgeBg, badgeFg) = categoryBadgeColors(item.category)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPreview)
            .testTag("file_asset_row_$index")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = item.sourceTag,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = item.domain,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = item.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = item.anchorText.takeIf { it.isNotBlank() && it != item.fileName } ?: item.url,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Accessible unsized IconButtons (48.dp touch target)
            IconButton(
                onClick = onPreview,
                modifier = Modifier.testTag("preview_asset_$index")
            ) {
                Icon(
                    imageVector = Icons.Filled.Visibility,
                    contentDescription = "Preview ${item.fileName}",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = onDownload,
                enabled = !isDownloading,
                modifier = Modifier.testTag("download_asset_$index")
            ) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = "Download ${item.fileName}",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onOpen,
                modifier = Modifier.testTag("open_asset_$index")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open ${item.fileName}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun categoryBadgeColors(category: FileCategory): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (category) {
        FileCategory.WEB_HTML -> scheme.primaryContainer to scheme.onPrimaryContainer
        FileCategory.SCRIPT_JS -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        FileCategory.STYLE_CSS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        FileCategory.DATA_CONFIG -> scheme.primaryContainer.copy(alpha = 0.72f) to scheme.primary
        FileCategory.DOCUMENT -> scheme.secondaryContainer.copy(alpha = 0.85f) to scheme.secondary
        FileCategory.MEDIA -> scheme.tertiaryContainer.copy(alpha = 0.75f) to scheme.tertiary
        FileCategory.ARCHIVE -> scheme.errorContainer to scheme.onErrorContainer
        FileCategory.OTHER, FileCategory.ALL -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
}
