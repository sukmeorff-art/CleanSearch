package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.search.extraction.ExtractedTable
import com.example.search.extraction.PageExtractionResult
import com.example.search.extraction.ScoredPhrase
import com.example.ui.PageExtractionUiState
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageExtractionSheet(
    state: PageExtractionUiState,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onSaveToLibrary: (PageExtractionResult) -> Unit,
    onShareMarkdown: (String, String) -> Unit,
    onSearchTerm: (String) -> Unit,
    onListen: (PageExtractionResult, Boolean) -> Unit = { _, _ -> }
) {
    if (state is PageExtractionUiState.Idle) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            when (state) {
                is PageExtractionUiState.Loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Algorithmic Page Extractor",
                            style = MaterialTheme.typography.titleMedium
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_close_dialog))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = state.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Parsing JSON-LD, stripping boilerplate, running LexRank, YAKE! & SVO…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                is PageExtractionUiState.Ready -> {
                    PageExtractionReadyContent(
                        extracted = state.result,
                        onDismiss = onDismiss,
                        onOpenUrl = onOpenUrl,
                        onCopyText = onCopyText,
                        onSaveToLibrary = onSaveToLibrary,
                        onShareMarkdown = onShareMarkdown,
                        onSearchTerm = onSearchTerm,
                        onListen = onListen
                    )
                }

                PageExtractionUiState.Idle -> Unit
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.PageExtractionReadyContent(
    extracted: PageExtractionResult,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyText: (String) -> Unit,
    onSaveToLibrary: (PageExtractionResult) -> Unit,
    onShareMarkdown: (String, String) -> Unit,
    onSearchTerm: (String) -> Unit,
    onListen: (PageExtractionResult, Boolean) -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = extracted.rootDomain,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.primary
                )
                extracted.metadata.schemaType?.let { type ->
                    MetaBadge("JSON-LD: $type")
                }
            }
            Text(
                text = extracted.metadata.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.testTag("close_page_extraction_button")
        ) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_close_dialog))
        }
    }

    Spacer(Modifier.height(6.dp))

    // Rich Telemetry Strip (Words, Read Time, Flesch-Kincaid, Boilerplate Stripped, Author)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MetaBadge("${extracted.wordCount} words")
        MetaBadge("${extracted.estimatedReadMinutes} min")
        MetaBadge("FK Grade ${String.format(Locale.US, "%.1f", extracted.qualityMetrics.fleschKincaidGrade)}")
        MetaBadge("Info ${(extracted.qualityMetrics.informationDensity * 100).toInt()}%")
        if (extracted.isLiveFetched) {
            MetaBadge("Markup ${(extracted.textToMarkupRatio * 100).toInt()}%")
            MetaBadge("${extracted.boilerplateStrippedBlocks} noise stripped")
        }
        extracted.metadata.author?.let { MetaBadge("By $it") }
        extracted.metadata.publisher?.let { MetaBadge(it) }
        extracted.metadata.publishedDate?.take(10)?.let { MetaBadge(it) }
    }

    if (!extracted.fetchNotice.isNullOrBlank()) {
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = extracted.fetchNotice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }

    Spacer(Modifier.height(10.dp))

    // 4-Tab Reader Selector
    val structuredCount = extracted.tables.size + extracted.codeBlocks.size + extracted.outboundCitations.size
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = activeTab == 0,
            onClick = { activeTab = 0 },
            leadingIcon = { Icon(Icons.Filled.Summarize, null, modifier = Modifier.size(15.dp)) },
            label = { Text("Summary") },
            modifier = Modifier.testTag("page_extract_tab_summary")
        )
        FilterChip(
            selected = activeTab == 1,
            onClick = { activeTab = 1 },
            leadingIcon = { Icon(Icons.Filled.Label, null, modifier = Modifier.size(15.dp)) },
            label = { Text("Signals & SVO") },
            modifier = Modifier.testTag("page_extract_tab_signals")
        )
        FilterChip(
            selected = activeTab == 2,
            onClick = { activeTab = 2 },
            leadingIcon = { Icon(Icons.Filled.DataObject, null, modifier = Modifier.size(15.dp)) },
            label = { Text(if (structuredCount > 0) "Structured ($structuredCount)" else "Structured") },
            modifier = Modifier.testTag("page_extract_tab_structured")
        )
        FilterChip(
            selected = activeTab == 3,
            onClick = { activeTab = 3 },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Article, null, modifier = Modifier.size(15.dp)) },
            label = { Text("Clean Text") },
            modifier = Modifier.testTag("page_extract_tab_text")
        )
    }

    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    LazyColumn(
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
    ) {
        when (activeTab) {
            // Tab 0: LexRank Summary & Document Outline
            0 -> {
                item {
                    Text(
                        text = "LEXRANK EXTRACTIVE SUMMARY",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(extracted.summarySentences) { sent ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = sent.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                if (extracted.headings.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "DOCUMENT STRUCTURE OUTLINE (H1–H3)",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    items(extracted.headings) { h ->
                        Text(
                            text = "${"  ".repeat((h.level - 1).coerceAtLeast(0))}H${h.level}  ${h.text}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Tab 1: Consensus Keyphrases, YAKE!, SVO Triples & Entities
            1 -> {
                if (extracted.consensusPhrases.isNotEmpty()) {
                    item {
                        PhraseSection(
                            title = "CONSENSUS KEYPHRASES (TEXTRANK + RAKE + YAKE!)",
                            phrases = extracted.consensusPhrases,
                            accent = MaterialTheme.colorScheme.primary,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            onSelect = {
                                onSearchTerm(it)
                                onDismiss()
                            }
                        )
                    }
                }
                if (extracted.knowledgeTriples.isNotEmpty()) {
                    item {
                        Text(
                            text = "EXTRACTED SVO KNOWLEDGE TRIPLES",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    items(extracted.knowledgeTriples) { triple ->
                        KnowledgeTripleCard(
                            triple = triple,
                            onSelectTerm = {
                                onSearchTerm(it)
                                onDismiss()
                            }
                        )
                    }
                }
                if (extracted.entities.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "STRUCTURED ENTITIES & IDENTIFIERS",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                extracted.entities.forEach { ent ->
                                    EntityPill(
                                        entity = ent,
                                        onClick = { onCopyText(ent.text) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Tab 2: JSON-LD Keywords, HTML Tables, Code Blocks, Outbound Citations
            2 -> {
                if (extracted.metadata.jsonLdKeywords.isEmpty() &&
                    extracted.tables.isEmpty() &&
                    extracted.codeBlocks.isEmpty() &&
                    extracted.outboundCitations.isEmpty()
                ) {
                    item {
                        Text(
                            text = "No HTML tables, code snippets, JSON-LD keywords, or external citation links were found in this document.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (extracted.metadata.jsonLdKeywords.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "SCHEMA.ORG / JSON-LD KEYWORDS",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                extracted.metadata.jsonLdKeywords.forEach { kw ->
                                    MetaBadge(kw)
                                }
                            }
                        }
                    }
                }

                if (extracted.tables.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.TableChart, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(15.dp))
                            Text(
                                text = "EXTRACTED HTML TABLES (${extracted.tables.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    items(extracted.tables) { table ->
                        ExtractedTableCard(table)
                    }
                }

                if (extracted.codeBlocks.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Code, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(15.dp))
                            Text(
                                text = "EXTRACTED CODE / FORMULA BLOCKS (${extracted.codeBlocks.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    items(extracted.codeBlocks) { block ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                if (!block.languageHint.isNullOrBlank()) {
                                    Text(
                                        text = block.languageHint.uppercase(Locale.ROOT),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                }
                                Text(
                                    text = block.code,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                if (extracted.outboundCitations.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Link, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                            Text(
                                text = "OUTBOUND CITATIONS & REFERENCES (${extracted.outboundCitations.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    items(extracted.outboundCitations) { link ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenUrl(link.url) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = link.anchorText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = link.rootDomain,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Tab 3: Clean Boilerplate-Free Text
            3 -> {
                items(extracted.cleanParagraphs) { paragraph ->
                    Text(
                        text = paragraph,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    val buildMarkdown: () -> String = {
        buildString {
            appendLine("# ${extracted.metadata.title}")
            appendLine("Source: ${extracted.sourceUrl}")
            extracted.metadata.author?.let { appendLine("Author: $it") }
            appendLine()
            appendLine("## LexRank Extractive Summary")
            extracted.summarySentences.forEach { appendLine("- ${it.text}") }
            if (extracted.consensusPhrases.isNotEmpty()) {
                appendLine()
                appendLine("## Consensus Keyphrases")
                appendLine(extracted.consensusPhrases.joinToString(", ") { it.phrase })
            }
            if (extracted.knowledgeTriples.isNotEmpty()) {
                appendLine()
                appendLine("## Extracted Facts")
                extracted.knowledgeTriples.forEach { appendLine("- **${it.subject}** *${it.predicate}* **${it.obj}**") }
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TextButton(
            onClick = { onListen(extracted, activeTab == 0) },
            modifier = Modifier.testTag("listen_page_extraction_button")
        ) {
            Icon(Icons.Filled.Headphones, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (activeTab == 0) "Listen Summary" else "Listen")
        }

        TextButton(
            onClick = { onSaveToLibrary(extracted) },
            modifier = Modifier.testTag("save_page_extraction_button")
        ) {
            Icon(Icons.Filled.BookmarkAdd, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Save")
        }

        TextButton(
            onClick = { onCopyText(buildMarkdown()) },
            modifier = Modifier.testTag("copy_page_markdown_button")
        ) {
            Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Copy MD")
        }

        TextButton(
            onClick = { onShareMarkdown(extracted.metadata.title, buildMarkdown()) },
            modifier = Modifier.testTag("share_page_markdown_button")
        ) {
            Icon(Icons.Filled.Share, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Share")
        }

        TextButton(onClick = { onOpenUrl(extracted.sourceUrl) }) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Open")
        }
    }
}

@Composable
private fun ExtractedTableCard(table: ExtractedTable) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (table.headers.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                        .padding(vertical = 5.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    table.headers.forEach { header ->
                        Text(
                            text = header,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(120.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            table.rows.forEach { row ->
                Row(
                    modifier = Modifier.padding(vertical = 3.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { cell ->
                        Text(
                            text = cell,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(120.dp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhraseSection(
    title: String,
    phrases: List<ScoredPhrase>,
    accent: Color,
    container: Color,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = accent
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            phrases.forEach { phrase ->
                RefineChip(
                    label = phrase.phrase,
                    score = phrase.score,
                    containerColor = container,
                    contentColor = accent,
                    onClick = { onSelect(phrase.phrase) }
                )
            }
        }
    }
}

@Composable
private fun MetaBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}
