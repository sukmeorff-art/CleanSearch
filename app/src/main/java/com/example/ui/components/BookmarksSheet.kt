package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.search.data.local.BookmarkEntity
import com.example.search.data.local.SavedExtractionEntity
import com.example.search.data.local.TopicMonitorEntity
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksSheet(
    bookmarks: List<BookmarkEntity>,
    savedExtractions: List<SavedExtractionEntity>,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShareText: (String, String) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onRemoveExtraction: (String) -> Unit,
    topicMonitors: List<TopicMonitorEntity> = emptyList(),
    ftsMatchedExtractions: List<SavedExtractionEntity>? = null,
    onSearchExtractionsFts: (String) -> Unit = {},
    onRunMonitor: (TopicMonitorEntity) -> Unit = {},
    onDeleteMonitor: (String) -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableIntStateOf(0) }
    var filterQuery by remember { mutableStateOf("") }
    var expandedExtractionId by remember { mutableStateOf<String?>(null) }

    val filteredBookmarks = remember(bookmarks, filterQuery) {
        if (filterQuery.isBlank()) bookmarks
        else bookmarks.filter {
            it.title.contains(filterQuery, ignoreCase = true) ||
                it.rootDomain.contains(filterQuery, ignoreCase = true) ||
                it.snippet.contains(filterQuery, ignoreCase = true)
        }
    }

    val filteredExtractions = remember(savedExtractions, filterQuery, ftsMatchedExtractions) {
        if (filterQuery.isBlank()) {
            savedExtractions
        } else if (ftsMatchedExtractions != null) {
            ftsMatchedExtractions
        } else {
            savedExtractions.filter {
                it.title.contains(filterQuery, ignoreCase = true) ||
                    it.summaryPreview.contains(filterQuery, ignoreCase = true) ||
                    it.markdownContent.contains(filterQuery, ignoreCase = true)
            }
        }
    }

    val filteredMonitors = remember(topicMonitors, filterQuery) {
        if (filterQuery.isBlank()) topicMonitors
        else topicMonitors.filter {
            it.name.contains(filterQuery, ignoreCase = true) ||
                it.queryOrUrl.contains(filterQuery, ignoreCase = true)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bookmark,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "${stringResource(R.string.label_library)} (${bookmarks.size + savedExtractions.size + topicMonitors.size})",
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_bookmarks_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_close_dialog)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // 3-Tab Library Switcher: Bookmarks, Offline Briefs & Pages, CLARIT Topic Monitors
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    leadingIcon = { Icon(Icons.Filled.Bookmark, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Bookmarks (${bookmarks.size})") },
                    modifier = Modifier.testTag("library_tab_bookmarks")
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    leadingIcon = { Icon(Icons.Filled.Description, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Briefs (${savedExtractions.size})") },
                    modifier = Modifier.testTag("library_tab_extractions")
                )
                FilterChip(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    leadingIcon = { Icon(Icons.Filled.NotificationsActive, null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Monitors (${topicMonitors.size})") },
                    modifier = Modifier.testTag("library_tab_monitors")
                )
            }

            if (
                (activeTab == 0 && bookmarks.isNotEmpty()) ||
                (activeTab == 1 && savedExtractions.isNotEmpty()) ||
                (activeTab == 2 && topicMonitors.isNotEmpty())
            ) {
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = {
                        filterQuery = it
                        onSearchExtractionsFts(it)
                    },
                    singleLine = true,
                    placeholder = {
                        Text(
                            when (activeTab) {
                                0 -> "Filter saved bookmarks…"
                                1 -> "Full-text FTS4 search offline briefs…"
                                else -> "Filter adaptive topic monitors…"
                            }
                        )
                    },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("library_search_input")
                )
            }

            Spacer(Modifier.height(12.dp))

            if (activeTab == 0) {
                if (filteredBookmarks.isEmpty()) {
                    EmptyLibraryCard(
                        title = if (bookmarks.isEmpty()) "No saved bookmarks yet" else "No bookmarks match \"$filterQuery\"",
                        subtitle = "Tap Save on any web, document, or image result to keep it stored locally on your device."
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(filteredBookmarks, key = { it.url }) { item ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.rootDomain,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = MonoFontFamily,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (!item.fileExtension.isNullOrBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = item.fileExtension.uppercase(Locale.ROOT),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = MonoFontFamily,
                                                    color = MaterialTheme.colorScheme.secondary,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.clickable { onOpenUrl(item.url) }
                                    )
                                    if (item.snippet.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = item.snippet,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(onClick = { onOpenUrl(item.url) }) {
                                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Open")
                                        }
                                        TextButton(onClick = { onCopyUrl(item.url) }) {
                                            Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Copy")
                                        }
                                        TextButton(onClick = { onShareText(item.title, "${item.title}\n${item.url}") }) {
                                            Icon(Icons.Filled.Share, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Share")
                                        }
                                        TextButton(onClick = { onRemoveBookmark(item.url) }) {
                                            Icon(
                                                Icons.Filled.DeleteOutline,
                                                null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Remove", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (activeTab == 1) {
                if (filteredExtractions.isEmpty()) {
                    EmptyLibraryCard(
                        title = if (savedExtractions.isEmpty()) "No offline briefs or pages saved" else "No briefs match \"$filterQuery\"",
                        subtitle = "Tap Save Brief in the Algorithmic Extraction panel or Save inside any Page Extraction sheet to store Markdown notes offline."
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(filteredExtractions, key = { it.id }) { item ->
                            val isExpanded = expandedExtractionId == item.id
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        expandedExtractionId = if (isExpanded) null else item.id
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = if (item.kind == "BRIEF") {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.tertiaryContainer
                                            }
                                        ) {
                                            Text(
                                                text = if (item.kind == "BRIEF") "RESEARCH BRIEF" else "EXTRACTED PAGE",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily,
                                                color = if (item.kind == "BRIEF") {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.tertiary
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = if (isExpanded) "Tap to collapse" else "Tap to read Markdown",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (isExpanded) item.markdownContent else item.summaryPreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = if (isExpanded) MonoFontFamily else null,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = if (isExpanded) 40 else 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(onClick = { onCopyUrl(item.markdownContent) }) {
                                            Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Copy MD")
                                        }
                                        TextButton(onClick = { onShareText(item.title, item.markdownContent) }) {
                                            Icon(Icons.Filled.Share, null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Share")
                                        }
                                        TextButton(onClick = { onRemoveExtraction(item.id) }) {
                                            Icon(
                                                Icons.Filled.DeleteOutline,
                                                null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Remove", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (filteredMonitors.isEmpty()) {
                    EmptyLibraryCard(
                        title = if (topicMonitors.isEmpty()) "No adaptive topic monitors saved" else "No monitors match \"$filterQuery\"",
                        subtitle = "Open the TREC-7 Lab tab after any query or Direct URL search and tap Save Monitor to persist its calibrated CLARIT threshold and relevance profile."
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(filteredMonitors, key = { it.id }) { monitor ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "CLARIT τ*=${String.format(Locale.US, "%.2f", monitor.calibratedThreshold)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer
                                        ) {
                                            Text(
                                                text = "${monitor.lastMatchedCount} matches",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (monitor.positiveFeedbackCount > 0 || monitor.negativeFeedbackCount > 0) {
                                            Text(
                                                text = "👍${monitor.positiveFeedbackCount} 👎${monitor.negativeFeedbackCount}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = MonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = monitor.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = monitor.queryOrUrl,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = {
                                                onRunMonitor(monitor)
                                                onDismiss()
                                            },
                                            modifier = Modifier.testTag("run_monitor_button")
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Run Monitor")
                                        }
                                        TextButton(onClick = { onDeleteMonitor(monitor.id) }) {
                                            Icon(
                                                Icons.Filled.DeleteOutline,
                                                null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Delete", color = MaterialTheme.colorScheme.error)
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
}

@Composable
private fun EmptyLibraryCard(
    title: String,
    subtitle: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 28.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Bookmark,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
