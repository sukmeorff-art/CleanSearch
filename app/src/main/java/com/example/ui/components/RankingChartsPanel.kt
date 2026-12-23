package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.search.engine.RankedSearchResult
import com.example.search.extraction.NoiseFilterSummary
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

/**
 * Zero-dependency Compose Canvas visual analytics panel comparing BM25F vs final Hybrid
 * ranking scores, top domain diversity, and Noise Shield removal ratio.
 */
@Composable
fun RankingChartsPanel(
    results: List<RankedSearchResult>,
    noiseSummary: NoiseFilterSummary?,
    onExportHtmlDossier: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (results.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    val okColor = MaterialTheme.colorScheme.secondary

    val topResults = remember(results) { results.take(6) }
    val maxScore = remember(topResults) {
        topResults.maxOfOrNull { maxOf(it.breakdown.finalScore, it.breakdown.bm25f) }?.coerceAtLeast(0.01) ?: 1.0
    }
    val domainCounts = remember(results) {
        results.groupingBy { it.rootDomain.ifBlank { "other" } }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(5)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ranking_charts_panel"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .testTag("ranking_charts_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        imageVector = Icons.Filled.BarChart,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Ranking Charts & Diversity",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse charts" else "Expand charts"
                )
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "TOP 6 RESULTS: FINAL HYBRID (SOLID) vs BM25F (ACCENT)",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    topResults.forEachIndexed { idx, res ->
                        val finalRatio = (res.breakdown.finalScore / maxScore).toFloat().coerceIn(0.02f, 1f)
                        val bm25Ratio = (res.breakdown.bm25f / maxScore).toFloat().coerceIn(0.02f, 1f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "#${idx + 1} ${res.rootDomain.take(14)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(108.dp)
                            )
                            Canvas(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(14.dp)
                            ) {
                                val r = CornerRadius(4f, 4f)
                                drawRoundRect(color = trackColor, size = Size(size.width, 6f), cornerRadius = r)
                                drawRoundRect(color = primaryColor, size = Size(size.width * finalRatio, 6f), cornerRadius = r)
                                drawRoundRect(
                                    color = trackColor,
                                    topLeft = Offset(0f, 8f),
                                    size = Size(size.width, 5f),
                                    cornerRadius = r
                                )
                                drawRoundRect(
                                    color = tertiaryColor,
                                    topLeft = Offset(0f, 8f),
                                    size = Size(size.width * bm25Ratio, 5f),
                                    cornerRadius = r
                                )
                            }
                            Text(
                                text = String.format(Locale.US, "%.2f", res.breakdown.finalScore),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                modifier = Modifier.width(34.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "DOMAIN DIVERSITY (${results.map { it.rootDomain }.toSet().size} UNIQUE HOSTS)",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                val maxCount = domainCounts.maxOfOrNull { it.value }?.coerceAtLeast(1) ?: 1
                domainCounts.forEach { (domain, count) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = domain,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(120.dp)
                        )
                        Canvas(
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                        ) {
                            val ratio = count.toFloat() / maxCount.toFloat()
                            drawRoundRect(color = trackColor, size = size, cornerRadius = CornerRadius(4f, 4f))
                            drawRoundRect(
                                color = okColor,
                                size = Size(size.width * ratio, size.height),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                        Text(
                            text = "$count",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            modifier = Modifier.width(20.dp)
                        )
                    }
                }

                if (noiseSummary != null && (noiseSummary.totalRemoved > 0 || results.isNotEmpty())) {
                    val kept = results.size
                    val cut = noiseSummary.totalRemoved
                    val total = (kept + cut).coerceAtLeast(1)
                    val keptFrac = kept.toFloat() / total.toFloat()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "NOISE SHIELD RATIO: $kept KEPT · $cut REMOVED (${noiseSummary.sponsoredCount} ADS, ${noiseSummary.trackerCount} TRACKERS)",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                    ) {
                        val r = CornerRadius(5f, 5f)
                        drawRoundRect(color = errorColor.copy(alpha = 0.75f), size = size, cornerRadius = r)
                        drawRoundRect(color = okColor, size = Size(size.width * keptFrac, size.height), cornerRadius = r)
                    }
                }
                if (onExportHtmlDossier != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(
                            onClick = onExportHtmlDossier,
                            modifier = Modifier.testTag("export_html_dossier_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Export HTML Dossier")
                        }
                    }
                }
            }
        }
    }
}
