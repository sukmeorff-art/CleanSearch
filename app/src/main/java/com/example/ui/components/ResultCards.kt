package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.SubcomposeAsyncImage
import com.example.R
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import com.example.search.extraction.AlgorithmicExtractors
import com.example.search.extraction.DocumentThumbnailStrip
import com.example.search.engine.FileCatalog
import com.example.search.engine.RankedSearchResult
import com.example.search.engine.ScoreBreakdown
import com.example.search.engine.TextAnalysis
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

@Composable
fun WebDocumentResultCard(
    rankIndex: Int,
    result: RankedSearchResult,
    queryTerms: List<String>,
    isBookmarked: Boolean,
    isDomainBoosted: Boolean,
    isBreakdownExpanded: Boolean,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShareResult: () -> Unit,
    onExtractPage: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleBoostDomain: () -> Unit,
    onBlockDomain: () -> Unit,
    onToggleBreakdown: () -> Unit,
    thumbnailStrip: DocumentThumbnailStrip? = null,
    isPositiveFeedback: Boolean = false,
    isNegativeFeedback: Boolean = false,
    onTogglePositiveFeedback: () -> Unit = {},
    onToggleNegativeFeedback: () -> Unit = {},
    onDownloadResult: (() -> Unit)? = null,
    onPreviewResult: (() -> Unit)? = null,
    onListenResult: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val inlineEntities = remember(result.id) {
        AlgorithmicExtractors.extractEntities(
            listOf(result.title, result.content, result.url),
            maxEntities = 4
        )
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isDomainBoosted) 1.5.dp else 1.dp,
            color = if (isDomainBoosted) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("result_card_$rankIndex")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Top Meta Strip: Rank #, Root Domain, Filetype Badge, Score Telemetry Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "#$rankIndex",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    val rankDelta = result.breakdown.rankDeltaVsBaseline
                    if (rankDelta != 0) {
                        val movedUp = rankDelta > 0
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (movedUp) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            },
                            modifier = Modifier.testTag("rank_diff_$rankIndex")
                        ) {
                            Text(
                                text = if (movedUp) "+${rankDelta}↑" else "${rankDelta}↓",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = if (movedUp) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (result.fileExtension != null) {
                        val fileCat = FileCatalog.categorize(result.fileExtension)
                        val (extBg, extFg) = categoryBadgeColors(fileCat)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = extBg,
                            modifier = Modifier.testTag("filetype_badge_$rankIndex")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = null,
                                    tint = extFg,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = result.fileExtension.uppercase(Locale.ROOT),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = extFg
                                )
                            }
                        }
                    }

                    if (isDomainBoosted) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = "×1.35",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (result.networkScope != "clearnet") {
                        val scopeLabel = when (result.networkScope) {
                            "onion" -> if (result.onionVersion != null) "ONION ${result.onionVersion}" else "ONION"
                            "i2p" -> "I2P"
                            "loki" -> "LOKI"
                            "ipfs" -> "IPFS"
                            "gov" -> "GOV"
                            "edu" -> "EDU"
                            "academic" -> "ACAD"
                            else -> result.networkScope.uppercase(Locale.ROOT)
                        }
                        val isDeadV2 = result.onionVersion == "v2"
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isDeadV2) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.testTag("network_badge_$rankIndex")
                        ) {
                            Text(
                                text = scopeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = if (isDeadV2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    if (result.noiseSignals.isNotEmpty()) {
                        val firstSig = result.noiseSignals.first()
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.testTag("noise_badge_$rankIndex")
                        ) {
                            Text(
                                text = if (result.noiseSignals.size > 1) "${firstSig.label} +${result.noiseSignals.size - 1}" else firstSig.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = result.displayUrl,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                // Interactive Score Pill
                Surface(
                    onClick = onToggleBreakdown,
                    shape = RoundedCornerShape(8.dp),
                    color = if (isBreakdownExpanded) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isBreakdownExpanded) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier.testTag("score_pill_$rankIndex")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Analytics,
                            contentDescription = stringResource(R.string.label_score_breakdown),
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = String.format(Locale.US, "%.2f", result.breakdown.finalScore),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Clickable Title
            Text(
                text = result.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenUrl(result.url) }
                    .testTag("result_title_$rankIndex")
            )

            // Highlighted Snippet
            if (result.content.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                HighlightedSnippet(
                    text = result.content,
                    queryTerms = queryTerms
                )
            }

            // NMSU Document Thumbnail Query-Density Map + CLARIT Calibrated Probability
            if (thumbnailStrip != null) {
                DocumentThumbnailDensityBar(
                    thumbnail = thumbnailStrip,
                    calibratedProbability = result.breakdown.calibratedProbability,
                    relevanceTier = result.breakdown.relevanceTier
                )
            }

            // Inline Extracted Entities (arXiv, DOI, Metrics, Acronyms)
            if (inlineEntities.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    inlineEntities.forEach { entity ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "${entity.kind.label}: ${entity.text}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Multi-Engine Consensus & Merged Duplicate Tags
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                result.engines.forEach { eng ->
                    val pos = result.engineRanks[eng]
                    val label = if (pos != null) "$eng #$pos" else eng
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                if (result.breakdown.mergedDuplicateCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MergeType,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "+${result.breakdown.mergedDuplicateCount} merged",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

                if (!result.publishedDate.isNullOrBlank()) {
                    Text(
                        text = result.publishedDate.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Expandable Score Telemetry Breakdown
            AnimatedVisibility(
                visible = isBreakdownExpanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                ScoreTelemetryPanel(
                    breakdown = result.breakdown,
                    mergedSources = result.mergedSources,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Action Strip: Extract, Open, Copy, Save Bookmark, One-Click Block Domain
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onExtractPage,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("extract_result_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesomeMosaic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_extract_page),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                // SMART / Rocchio Interactive Relevance Feedback controls
                TextButton(
                    onClick = onTogglePositiveFeedback,
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("feedback_pos_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ThumbUp,
                        contentDescription = "Mark relevant for Rocchio re-ranking",
                        tint = if (isPositiveFeedback) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = if (isPositiveFeedback) "Rel +" else "Rel",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isPositiveFeedback) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TextButton(
                    onClick = onToggleNegativeFeedback,
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("feedback_neg_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ThumbDown,
                        contentDescription = "Mark irrelevant for Rocchio demotion",
                        tint = if (isNegativeFeedback) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }

                if (onListenResult != null) {
                    TextButton(
                        onClick = onListenResult,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("listen_result_$rankIndex")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Headphones,
                            contentDescription = "Listen aloud with Australian voice",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Listen",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (onPreviewResult != null) {
                    TextButton(
                        onClick = onPreviewResult,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("preview_result_$rankIndex")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Visibility,
                            contentDescription = "Preview file",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Preview",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                if (onDownloadResult != null) {
                    TextButton(
                        onClick = onDownloadResult,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("download_result_$rankIndex")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "Download file",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Save File",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                TextButton(
                    onClick = { onOpenUrl(result.url) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("open_result_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_open_browser), style = MaterialTheme.typography.labelLarge)
                }

                TextButton(
                    onClick = { onCopyUrl(result.url) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("copy_result_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Copy", style = MaterialTheme.typography.labelLarge)
                }

                TextButton(
                    onClick = onShareResult,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("share_result_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_share), style = MaterialTheme.typography.labelLarge)
                }

                TextButton(
                    onClick = onToggleBookmark,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("bookmark_result_$rankIndex")
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = null,
                        tint = if (isBookmarked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isBookmarked) stringResource(R.string.action_saved_bookmark) else stringResource(R.string.action_save_bookmark),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isBookmarked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TextButton(
                    onClick = onToggleBoostDomain,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("boost_domain_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.TrendingUp,
                        contentDescription = null,
                        tint = if (isDomainBoosted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isDomainBoosted) stringResource(R.string.action_boosted_domain) else stringResource(R.string.action_boost_domain),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isDomainBoosted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TextButton(
                    onClick = onBlockDomain,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("block_domain_$rankIndex")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_block_domain),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
fun ScoreTelemetryPanel(
    breakdown: ScoreBreakdown,
    mergedSources: List<String>,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "HYBRID RANKING TELEMETRY",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Coverage ${breakdown.matchedTerms}/${breakdown.totalQueryTerms} (${(breakdown.coverageRatio * 100).toInt()}%)",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            MetricBarRow("BM25F Lexical", breakdown.bm25f, maxVal = 8.0, color = MaterialTheme.colorScheme.primary)
            MetricBarRow("RRF Consensus", breakdown.rrf, maxVal = 4.0, color = MaterialTheme.colorScheme.tertiary)
            if (breakdown.hmmLmScore > 0.01) {
                MetricBarRow("HMM Lang Mod", breakdown.hmmLmScore, maxVal = 3.0, color = MaterialTheme.colorScheme.primary)
            }
            if (breakdown.hybridNgramScore > 0.01) {
                MetricBarRow("Char N-Gram", breakdown.hybridNgramScore, maxVal = 2.5, color = MaterialTheme.colorScheme.tertiary)
            }
            if (breakdown.inqueryBeliefScore > 0.01) {
                MetricBarRow("INQUERY Bel.", breakdown.inqueryBeliefScore, maxVal = 2.5, color = MaterialTheme.colorScheme.secondary)
            }
            if (breakdown.twoStagePrfBonus > 0.01) {
                MetricBarRow("2-Stage PRF", breakdown.twoStagePrfBonus, maxVal = 2.0, color = MaterialTheme.colorScheme.primary)
            }
            if (breakdown.spreadingActivationScore > 0.01) {
                MetricBarRow("Spreading Act", breakdown.spreadingActivationScore, maxVal = 1.5, color = MaterialTheme.colorScheme.tertiary)
            }
            if (breakdown.phoneticScore > 0.01) {
                MetricBarRow("Phonetic SDR", breakdown.phoneticScore, maxVal = 2.0, color = MaterialTheme.colorScheme.secondary)
            }
            if (kotlin.math.abs(breakdown.rocchioFeedbackDelta) > 0.01) {
                val isPos = breakdown.rocchioFeedbackDelta > 0.0
                MetricBarRow(
                    label = if (isPos) "Rocchio +FB" else "Rocchio −FB",
                    value = kotlin.math.abs(breakdown.rocchioFeedbackDelta),
                    maxVal = 3.5,
                    color = if (isPos) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
                )
            }
            MetricBarRow("Min-Span Prox", breakdown.proximityScore, maxVal = 1.5, color = MaterialTheme.colorScheme.secondary)
            MetricBarRow("Phrase Bonus", breakdown.phraseBonus, maxVal = 2.0, color = MaterialTheme.colorScheme.secondary)
            if (breakdown.freshnessBonus > 0.01) {
                MetricBarRow("Freshness Decay", breakdown.freshnessBonus, maxVal = 1.0, color = MaterialTheme.colorScheme.tertiary)
            }
            if (breakdown.calibratedProbability > 0.0) {
                MetricBarRow("CLARIT Prob.", breakdown.calibratedProbability, maxVal = 1.0, color = MaterialTheme.colorScheme.tertiary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "AND-ness ×${String.format(Locale.US, "%.2f", breakdown.coverageMultiplier)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "MMR Diversity ×${String.format(Locale.US, "%.2f", breakdown.diversityMultiplier)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = if (breakdown.diversityMultiplier < 0.99) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (breakdown.domainBoostMultiplier > 1.01 || breakdown.fuzzyMatches > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (breakdown.domainBoostMultiplier > 1.01) {
                        Text(
                            text = "Trusted Domain Boost ×${String.format(Locale.US, "%.2f", breakdown.domainBoostMultiplier)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (breakdown.fuzzyMatches > 0) {
                        Text(
                            text = "Fuzzy Typo Matches: ${breakdown.fuzzyMatches}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (mergedSources.isNotEmpty()) {
                Text(
                    text = "Shingle-merged mirrors: ${mergedSources.distinct().joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = MonoFontFamily,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@Composable
private fun MetricBarRow(
    label: String,
    value: Double,
    maxVal: Double,
    color: Color
) {
    val progress = (value / maxVal).toFloat().coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp)
        )
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(CircleShape)
        )
        Text(
            text = String.format(Locale.US, "%.2f", value),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(38.dp)
        )
    }
}

@Composable
private fun HighlightedSnippet(
    text: String,
    queryTerms: List<String>
) {
    val highlightColor = MaterialTheme.colorScheme.primary
    val stems = remember(queryTerms) {
        queryTerms.map { TextAnalysis.stemToken(it) }.toSet()
    }
    val exactSet = remember(queryTerms) {
        queryTerms.map { it.lowercase(Locale.ROOT) }.toSet()
    }

    val annotated = remember(text, exactSet, stems, highlightColor) {
        buildAnnotatedString {
            val words = text.split(Regex("(?<=\\s)|(?=\\s)"))
            words.forEach { segment ->
                val cleaned = segment.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]"), "")
                val matched = cleaned.length > 1 && (cleaned in exactSet || TextAnalysis.stemToken(cleaned) in stems)
                if (matched) {
                    withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold)) {
                        append(segment)
                    }
                } else {
                    append(segment)
                }
            }
        }
    }

    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun ImageResultGridCard(
    rankIndex: Int,
    result: RankedSearchResult,
    isBookmarked: Boolean,
    onPreview: () -> Unit,
    onToggleBookmark: () -> Unit,
    onBlockDomain: () -> Unit,
    modifier: Modifier = Modifier
) {
    val imageModel = result.thumbnailUrl ?: result.imgSrc

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onPreview)
            .testTag("image_card_$rankIndex")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                SubcomposeAsyncImage(
                    model = imageModel,
                    contentDescription = result.title.ifBlank { stringResource(R.string.cd_image_result) },
                    contentScale = ContentScale.Crop,
                    loading = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    },
                    error = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.BrokenImage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Gradient overlay for legibility of badges
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                )

                // Rank & Score badge top-left
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = "#$rankIndex · ${String.format(Locale.US, "%.1f", result.breakdown.finalScore)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }

                if (!result.resolution.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.Black.copy(alpha = 0.7f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = result.resolution,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = result.rootDomain,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row {
                        IconButton(
                            onClick = onToggleBookmark,
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("image_bookmark_$rankIndex")
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                contentDescription = stringResource(R.string.action_save_bookmark),
                                tint = if (isBookmarked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onBlockDomain,
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("image_block_$rankIndex")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Block,
                                contentDescription = stringResource(R.string.action_block_domain),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImageLightboxDialog(
    result: RankedSearchResult,
    isBookmarked: Boolean,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyUrl: (String) -> Unit,
    onToggleBookmark: () -> Unit,
    onBlockDomain: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .padding(vertical = 24.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = result.rootDomain,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_lightbox_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_close_dialog)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    SubcomposeAsyncImage(
                        model = result.imgSrc ?: result.thumbnailUrl,
                        contentDescription = result.title,
                        contentScale = ContentScale.Fit,
                        loading = { CircularProgressIndicator() },
                        error = {
                            Icon(
                                imageVector = Icons.Filled.BrokenImage,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp)
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (!result.resolution.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Resolution: ${result.resolution}  ·  Engines: ${result.engines.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))
                ScoreTelemetryPanel(
                    breakdown = result.breakdown,
                    mergedSources = result.mergedSources
                )

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { onOpenUrl(result.imgSrc ?: result.url) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open")
                    }
                    TextButton(onClick = { onCopyUrl(result.imgSrc ?: result.url) }) {
                        Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy")
                    }
                    TextButton(onClick = onToggleBookmark) {
                        Icon(
                            if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isBookmarked) "Saved" else "Save")
                    }
                    TextButton(
                        onClick = {
                            onBlockDomain()
                            onDismiss()
                        }
                    ) {
                        Icon(
                            Icons.Filled.Block,
                            null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Block", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
