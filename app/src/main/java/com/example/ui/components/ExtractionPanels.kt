package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.search.extraction.CorpusExtraction
import com.example.search.extraction.EntityKind
import com.example.search.extraction.ExtractedEntity
import com.example.search.extraction.KnowledgeTriple
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CorpusExtractionPanel(
    extraction: CorpusExtraction,
    isExpanded: Boolean,
    selectedClusterId: String?,
    onToggleExpanded: () -> Unit,
    onRefineTerm: (String) -> Unit,
    onSelectCluster: (String?) -> Unit,
    onCopySummary: (String) -> Unit,
    onExportBrief: () -> Unit,
    onSaveBrief: () -> Unit,
    onShareBrief: () -> Unit,
    onApplyShortQuery: (String) -> Unit = onRefineTerm,
    onFilterLocalConcept: (String, List<Int>) -> Unit = { _, _ -> },
    activeConceptFilter: String? = null,
    onSaveTopicMonitor: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (extraction.consensusKeyphrases.isEmpty() &&
        extraction.summarySentences.isEmpty() &&
        extraction.entities.isEmpty()
    ) return

    var activeTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Summary", "Keyphrases", "Knowledge", "Entities", "Clusters", "TREC-7 Lab")

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("corpus_extraction_panel")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded)
                    .testTag("toggle_extraction_panel"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Hub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.label_algorithmic_extraction),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "LexRank · TextRank · RAKE · YAKE! · TREC-7 · ${extraction.extractionTimeMs}ms",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Icon(
                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse extraction panel" else "Expand extraction panel",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    // Linguistic Quality & Source Classification Strip
                    extraction.qualityMetrics?.let { q ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QualityTag(q.sourceCategory, MaterialTheme.colorScheme.tertiary)
                            QualityTag("FK Grade ${String.format(Locale.US, "%.1f", q.fleschKincaidGrade)}", MaterialTheme.colorScheme.primary)
                            QualityTag("Density ${(q.informationDensity * 100).toInt()}%", MaterialTheme.colorScheme.secondary)
                            QualityTag("Diversity ${(q.lexicalDiversity * 100).toInt()}%", MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    // 5-Tab Mini Selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tabs.forEachIndexed { idx, label ->
                            val knowledgeCount = extraction.knowledgeTriples.size +
                                extraction.corroboratedClaims.size +
                                extraction.metricComparisons.size
                            val countSuffix = when (idx) {
                                1 -> " (${extraction.consensusKeyphrases.size})"
                                2 -> if (knowledgeCount > 0) " ($knowledgeCount)" else ""
                                3 -> " (${extraction.entities.size})"
                                4 -> if (extraction.clusters.isNotEmpty()) " (${extraction.clusters.size})" else ""
                                else -> ""
                            }
                            FilterChip(
                                selected = activeTab == idx,
                                onClick = { activeTab = idx },
                                label = {
                                    Text(
                                        text = "$label$countSuffix",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.testTag("extraction_tab_$idx")
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    when (activeTab) {
                        // Tab 0: LexRank Multi-Doc Summary + RM3 Expansion + Brief Export
                        0 -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (extraction.summarySentences.isEmpty()) {
                                    Text(
                                        text = "Not enough multi-sentence content to compute LexRank centrality.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    extraction.summarySentences.forEach { sentence ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = sentence.text,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Spacer(Modifier.height(4.dp))
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    val src = buildString {
                                                        if (sentence.sourceRank != null) append("#${sentence.sourceRank} ")
                                                        if (!sentence.sourceDomain.isNullOrBlank()) append(sentence.sourceDomain)
                                                    }
                                                    Text(
                                                        text = src,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = MonoFontFamily,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    Text(
                                                        text = "LexRank ${String.format(Locale.US, "%.2f", sentence.score)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = MonoFontFamily,
                                                        color = MaterialTheme.colorScheme.tertiary
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        TextButton(
                                            onClick = {
                                                val combined = extraction.summarySentences.joinToString("\n• ", prefix = "• ") { it.text }
                                                onCopySummary(combined)
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("copy_lexrank_summary")
                                        ) {
                                            Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Copy", style = MaterialTheme.typography.labelMedium)
                                        }
                                        TextButton(
                                            onClick = onSaveBrief,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("save_research_brief_button")
                                        ) {
                                            Icon(Icons.Filled.BookmarkAdd, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Save Brief", style = MaterialTheme.typography.labelMedium)
                                        }
                                        TextButton(
                                            onClick = onExportBrief,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("export_research_brief_button")
                                        ) {
                                            Icon(Icons.Filled.Description, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Copy MD", style = MaterialTheme.typography.labelMedium)
                                        }
                                        TextButton(
                                            onClick = onShareBrief,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("share_research_brief_button")
                                        ) {
                                            Icon(Icons.Filled.Share, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Share", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }

                                if (extraction.rm3ExpansionTerms.isNotEmpty()) {
                                    Text(
                                        text = "RM3 QUERY EXPANSION — TAP TO REFINE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        extraction.rm3ExpansionTerms.forEach { term ->
                                            RefineChip(
                                                label = "+ ${term.phrase}",
                                                score = term.score,
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.secondary,
                                                onClick = { onRefineTerm(term.phrase) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Tab 1: Cross-Algorithm Consensus + YAKE! + TextRank + RAKE
                        1 -> {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (extraction.consensusKeyphrases.isNotEmpty()) {
                                    Text(
                                        text = "CROSS-ALGORITHM CONSENSUS (TEXTRANK + RAKE + YAKE!)",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        extraction.consensusKeyphrases.forEach { kp ->
                                            val tag = if (kp.agreedAlgorithms.size > 1) "${kp.agreedAlgorithms.size}/3" else kp.algorithm
                                            RefineChip(
                                                label = "${kp.phrase} [$tag]",
                                                score = kp.score,
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.primary,
                                                onClick = { onRefineTerm(kp.phrase) }
                                            )
                                        }
                                    }
                                }

                                if (extraction.yakeKeyphrases.isNotEmpty()) {
                                    Text(
                                        text = "YAKE! 5-FEATURE STATISTICAL KEYPHRASES",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        extraction.yakeKeyphrases.take(6).forEach { kp ->
                                            RefineChip(
                                                label = kp.phrase,
                                                score = kp.score,
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.secondary,
                                                onClick = { onRefineTerm(kp.phrase) }
                                            )
                                        }
                                    }
                                }

                                if (extraction.rakeKeyphrases.isNotEmpty()) {
                                    Text(
                                        text = "RAKE DEGREE/FREQUENCY PHRASES",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        extraction.rakeKeyphrases.take(6).forEach { kp ->
                                            RefineChip(
                                                label = kp.phrase,
                                                score = kp.score,
                                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                contentColor = MaterialTheme.colorScheme.tertiary,
                                                onClick = { onRefineTerm(kp.phrase) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Tab 2: Corroborated Claims, Metric Matrix & SVO Knowledge Triples
                        2 -> {
                            val hasKnowledge = extraction.corroboratedClaims.isNotEmpty() ||
                                extraction.metricComparisons.isNotEmpty() ||
                                extraction.knowledgeTriples.isNotEmpty()
                            if (!hasKnowledge) {
                                Text(
                                    text = "No deterministic facts, cross-domain corroborations, or benchmarks extracted from current snippets.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (extraction.corroboratedClaims.isNotEmpty()) {
                                        Text(
                                            text = "CROSS-DOMAIN CORROBORATED CLAIMS (≥2 SOURCES)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        extraction.corroboratedClaims.forEach { item ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Verified,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Text(
                                                            text = "Confirmed by ${item.supportingDomains.size} independent domains",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontFamily = MonoFontFamily,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                    Text(
                                                        text = item.claim,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = item.supportingDomains.joinToString(" · "),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = MonoFontFamily,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (extraction.metricComparisons.isNotEmpty()) {
                                        Text(
                                            text = "QUANTITATIVE METRIC COMPARISON",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            extraction.metricComparisons.take(6).forEach { row ->
                                                Surface(
                                                    shape = RoundedCornerShape(9.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalAlignment = Alignment.Top
                                                    ) {
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = MaterialTheme.colorScheme.secondaryContainer
                                                        ) {
                                                            Text(
                                                                text = row.metricValue,
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontFamily = MonoFontFamily,
                                                                color = MaterialTheme.colorScheme.secondary,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(
                                                                text = row.context,
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurface
                                                            )
                                                            Text(
                                                                text = "#${row.sourceRank} ${row.sourceDomain}",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontFamily = MonoFontFamily,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (extraction.knowledgeTriples.isNotEmpty()) {
                                        Text(
                                            text = "OPEN-IE KNOWLEDGE TRIPLES (SUBJECT → PREDICATE → OBJECT)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = MonoFontFamily,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                        extraction.knowledgeTriples.forEach { triple ->
                                            KnowledgeTripleCard(
                                                triple = triple,
                                                onSelectTerm = onRefineTerm
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Tab 3: Structured Entities & Identifiers
                        3 -> {
                            if (extraction.entities.isEmpty()) {
                                Text(
                                    text = "No structured identifiers (arXiv, DOI, RFC, CVE, metrics, acronyms) detected.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    extraction.entities.forEach { entity ->
                                        EntityPill(
                                            entity = entity,
                                            onClick = { onRefineTerm(entity.text) }
                                        )
                                    }
                                }
                            }
                        }

                        // Tab 4: TF-IDF Cosine Topic Clusters
                        4 -> {
                            if (extraction.clusters.isEmpty()) {
                                Text(
                                    text = "Results are tightly focused around one topic or too few to partition into sub-clusters. Lower the Cluster Threshold slider in Filters to split finer topics.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "TF-IDF COSINE CLUSTERS — TAP TO FILTER RESULTS",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = selectedClusterId == null,
                                            onClick = { onSelectCluster(null) },
                                            label = { Text("All Results", style = MaterialTheme.typography.labelMedium) }
                                        )
                                        extraction.clusters.forEach { cluster ->
                                            FilterChip(
                                                selected = selectedClusterId == cluster.id,
                                                onClick = { onSelectCluster(cluster.id) },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Filled.Category,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = "${cluster.label} (${cluster.resultIds.size})",
                                                        style = MaterialTheme.typography.labelMedium
                                                    )
                                                },
                                                modifier = Modifier.testTag("cluster_chip_${cluster.id}")
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Tab 5: TREC-7 Algorithmic Lab
                        else -> {
                            Trec7LabTabContent(
                                insights = extraction.trec7Insights,
                                onRefineTerm = onRefineTerm,
                                onApplyShortQuery = onApplyShortQuery,
                                onFilterLocalConcept = onFilterLocalConcept,
                                activeConceptFilter = activeConceptFilter,
                                onSaveTopicMonitor = onSaveTopicMonitor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KnowledgeTripleCard(
    triple: KnowledgeTriple,
    onSelectTerm: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onSelectTerm(triple.subject) }
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = triple.subject,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = triple.predicate,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = "→ ${triple.obj}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val src = buildString {
                    if (triple.sourceRank != null) append("#${triple.sourceRank} ")
                    if (!triple.sourceDomain.isNullOrBlank()) append(triple.sourceDomain)
                }
                Text(
                    text = src,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "conf ${(triple.confidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@Composable
internal fun QualityTag(text: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = accent,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
internal fun RefineChip(
    label: String,
    score: Double,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = String.format(Locale.US, "%.1f", score),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = contentColor
            )
        }
    }
}

@Composable
fun EntityPill(
    entity: ExtractedEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val badgeColor = when (entity.kind) {
        EntityKind.ARXIV, EntityKind.DOI, EntityKind.RFC, EntityKind.CVE -> MaterialTheme.colorScheme.primary
        EntityKind.METRIC -> MaterialTheme.colorScheme.tertiary
        EntityKind.ACRONYM -> MaterialTheme.colorScheme.secondary
        EntityKind.VERSION, EntityKind.DATE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = entity.kind.label,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = MonoFontFamily,
                color = badgeColor
            )
            Text(
                text = entity.text,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (entity.frequency > 1) {
                Text(
                    text = "×${entity.frequency}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
