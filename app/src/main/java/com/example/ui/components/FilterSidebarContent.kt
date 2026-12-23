package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.search.data.local.BlockedDomainEntity
import com.example.search.data.local.BoostedDomainEntity
import com.example.search.data.local.ProxyConfig
import com.example.search.data.local.UserSettings
import com.example.search.engine.NoiseShieldMode
import com.example.search.engine.RankingConfig
import com.example.search.engine.RankingPreset
import com.example.search.engine.SafeSearchLevel
import com.example.search.engine.SearchLanguage
import com.example.search.engine.TimeRange
import com.example.search.extraction.ExtractionConfig
import com.example.ui.ConnectionUiState
import com.example.ui.theme.MonoFontFamily
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilterSidebarContent(
    settings: UserSettings,
    blockedDomains: List<BlockedDomainEntity>,
    boostedDomains: List<BoostedDomainEntity>,
    connectionState: ConnectionUiState,
    showCloseButton: Boolean,
    onClose: () -> Unit,
    onUpdateInstanceUrl: (String) -> Unit,
    onUpdateFallbackInstances: (String) -> Unit,
    onTestConnection: (String) -> Unit,
    onUpdateTimeRange: (TimeRange) -> Unit,
    onUpdateLanguage: (SearchLanguage) -> Unit,
    onUpdateSafeSearch: (SafeSearchLevel) -> Unit,
    onUpdateNoiseShield: (NoiseShieldMode) -> Unit = {},
    onUpdateProxyConfig: (ProxyConfig) -> Unit = {},
    onApplyPreset: (RankingPreset) -> Unit,
    onUpdateRankingConfig: ((RankingConfig) -> RankingConfig) -> Unit,
    onUpdateExtractionConfig: ((ExtractionConfig) -> ExtractionConfig) -> Unit,
    onResetDefaults: () -> Unit,
    onAddBoostedDomain: (String) -> Unit,
    onRemoveBoostedDomain: (String) -> Unit,
    onAddBlockedDomain: (String) -> Unit,
    onRemoveBlockedDomain: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var urlDraft by remember { mutableStateOf(settings.instanceUrl) }
    var fallbackDraft by remember { mutableStateOf(settings.fallbackInstances) }
    var proxyHostDraft by remember { mutableStateOf(settings.proxyConfig.host) }
    var proxyPortDraft by remember { mutableStateOf(settings.proxyConfig.port.toString()) }
    var boostDraft by remember { mutableStateOf("") }
    var blockDraft by remember { mutableStateOf("") }

    LaunchedEffect(settings.instanceUrl) {
        if (urlDraft != settings.instanceUrl) {
            urlDraft = settings.instanceUrl
        }
    }
    LaunchedEffect(settings.fallbackInstances) {
        if (fallbackDraft != settings.fallbackInstances) {
            fallbackDraft = settings.fallbackInstances
        }
    }
    LaunchedEffect(settings.proxyConfig) {
        if (proxyHostDraft != settings.proxyConfig.host) proxyHostDraft = settings.proxyConfig.host
        if (proxyPortDraft != settings.proxyConfig.port.toString()) proxyPortDraft = settings.proxyConfig.port.toString()
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Drawer Header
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
                    imageVector = Icons.Filled.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.action_filters),
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            if (showCloseButton) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("close_filters_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_close_dialog)
                    )
                }
            }
        }

        // Section 1: SearXNG Instance Configuration
        SectionTitle(icon = Icons.Filled.Dns, title = stringResource(R.string.label_instance_url))

        OutlinedTextField(
            value = urlDraft,
            onValueChange = { urlDraft = it },
            singleLine = true,
            label = { Text("SearXNG or Any Search URL ({query})") },
            placeholder = { Text("https://html.duckduckgo.com/html/?q={query}") },
            supportingText = {
                Text(
                    text = "Supports SearXNG, {query}/%s templates, JSON APIs, RSS, or HTML search URLs.",
                    style = MaterialTheme.typography.labelSmall
                )
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("instance_url_input")
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val endpointPresets = listOf(
                Triple("Termux :8080", "http://127.0.0.1:8080", "preset_endpoint_termux"),
                Triple("LAN IP", "http://192.168.1.50:8080", "preset_endpoint_lan"),
                Triple("DDG HTML", "https://html.duckduckgo.com/html/?q={query}", "preset_endpoint_ddg"),
                Triple("Marginalia", "https://search.marginalia.nu/search?query={query}", "preset_endpoint_marginalia"),
                Triple("Mojeek", "https://www.mojeek.com/search?q={query}", "preset_endpoint_mojeek"),
                Triple("Wiby", "https://wiby.me/?q={query}", "preset_endpoint_wiby"),
                Triple("arXiv API", "https://export.arxiv.org/api/query?search_query=all:{query}&max_results=15", "preset_endpoint_arxiv"),
                Triple("Wikipedia", "https://en.wikipedia.org/w/api.php?action=opensearch&search={query}&limit=15&format=json", "preset_endpoint_wikipedia"),
                Triple("HN Algolia", "https://hn.algolia.com/api/v1/search?query={query}", "preset_endpoint_hn")
            )
            endpointPresets.forEach { (label, presetUrl, tag) ->
                OutlinedButton(
                    onClick = {
                        urlDraft = presetUrl
                        onUpdateInstanceUrl(presetUrl)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag(tag)
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onUpdateInstanceUrl(urlDraft) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("save_instance_url_button")
            ) {
                Text("Save URL")
            }
            OutlinedButton(
                onClick = { onTestConnection(urlDraft) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("test_connection_button")
            ) {
                if (connectionState is ConnectionUiState.Checking) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text(stringResource(R.string.action_test_connection))
                }
            }
        }

        when (connectionState) {
            is ConnectionUiState.Connected -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = connectionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            is ConnectionUiState.Failed -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = connectionState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
            else -> Unit
        }

        // Automatic Multi-Instance Failover Endpoints
        OutlinedTextField(
            value = fallbackDraft,
            onValueChange = { fallbackDraft = it },
            maxLines = 3,
            label = { Text(stringResource(R.string.label_fallback_instances)) },
            placeholder = { Text("https://backup1.example, http://192.168.1.51:8080") },
            supportingText = {
                Text(
                    text = "Comma-separated backup endpoints used automatically if primary fails.",
                    style = MaterialTheme.typography.labelSmall
                )
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("fallback_instances_input")
        )
        OutlinedButton(
            onClick = { onUpdateFallbackInstances(fallbackDraft) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("save_fallbacks_button")
        ) {
            Text("Save Fallback Pool")
        }

        // Optional SOCKS5 / Tor / HTTP Proxy Routing
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "SOCKS5 / Tor Proxy",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = "Route searches & crawls via Orbot (127.0.0.1:9050) or custom proxy",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = settings.proxyConfig.enabled,
                onCheckedChange = { enabled ->
                    onUpdateProxyConfig(
                        settings.proxyConfig.copy(
                            enabled = enabled,
                            host = proxyHostDraft.trim().ifBlank { "127.0.0.1" },
                            port = proxyPortDraft.toIntOrNull()?.coerceIn(1, 65535) ?: 9050
                        )
                    )
                },
                modifier = Modifier.testTag("proxy_enabled_switch")
            )
        }
        if (settings.proxyConfig.enabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = settings.proxyConfig.type == "SOCKS",
                    onClick = { onUpdateProxyConfig(settings.proxyConfig.copy(type = "SOCKS")) },
                    label = { Text("SOCKS5 / Tor") },
                    modifier = Modifier.testTag("proxy_type_socks")
                )
                FilterChip(
                    selected = settings.proxyConfig.type == "HTTP",
                    onClick = { onUpdateProxyConfig(settings.proxyConfig.copy(type = "HTTP")) },
                    label = { Text("HTTP") },
                    modifier = Modifier.testTag("proxy_type_http")
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = proxyHostDraft,
                    onValueChange = { proxyHostDraft = it },
                    singleLine = true,
                    label = { Text("Host") },
                    modifier = Modifier.weight(1.7f).testTag("proxy_host_input")
                )
                OutlinedTextField(
                    value = proxyPortDraft,
                    onValueChange = { proxyPortDraft = it.filter { ch -> ch.isDigit() }.take(5) },
                    singleLine = true,
                    label = { Text("Port") },
                    modifier = Modifier.weight(1f).testTag("proxy_port_input")
                )
            }
            OutlinedButton(
                onClick = {
                    onUpdateProxyConfig(
                        settings.proxyConfig.copy(
                            host = proxyHostDraft.trim().ifBlank { "127.0.0.1" },
                            port = proxyPortDraft.toIntOrNull()?.coerceIn(1, 65535) ?: 9050
                        )
                    )
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("save_proxy_button")
            ) {
                Text("Apply Proxy Settings")
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 2: Time Range, Language, SafeSearch
        Text(
            text = stringResource(R.string.label_time_range),
            style = MaterialTheme.typography.titleSmall
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TimeRange.entries.forEach { range ->
                FilterChip(
                    selected = settings.timeRange == range,
                    onClick = { onUpdateTimeRange(range) },
                    label = { Text(range.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        Text(
            text = stringResource(R.string.label_language),
            style = MaterialTheme.typography.titleSmall
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SearchLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = settings.language == lang,
                    onClick = { onUpdateLanguage(lang) },
                    label = { Text(lang.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        Text(
            text = "SafeSearch",
            style = MaterialTheme.typography.titleSmall
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SafeSearchLevel.entries.forEach { level ->
                FilterChip(
                    selected = settings.safeSearch == level,
                    onClick = { onUpdateSafeSearch(level) },
                    label = { Text(level.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        Text(
            text = "Noise & Sponsored Shield",
            style = MaterialTheme.typography.titleSmall
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            NoiseShieldMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.noiseShieldMode == mode,
                    onClick = { onUpdateNoiseShield(mode) },
                    label = { Text(mode.shortLabel, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("drawer_shield_${mode.name.lowercase(Locale.ROOT)}")
                )
            }
        }
        Text(
            text = settings.noiseShieldMode.description,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 3: Hybrid Ranking Algorithm Sliders (Live Re-Ranking)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.label_ranking_weights),
                style = MaterialTheme.typography.titleSmall
            )
            TextButton(
                onClick = onResetDefaults,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.testTag("reset_weights_button")
            ) {
                Icon(Icons.Filled.RestartAlt, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_reset_defaults), style = MaterialTheme.typography.labelMedium)
            }
        }

        // One-Tap Ranking Presets
        Text(
            text = stringResource(R.string.label_ranking_presets),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RankingPreset.entries.forEach { preset ->
                FilterChip(
                    selected = settings.rankingConfig == preset.config,
                    onClick = { onApplyPreset(preset) },
                    label = { Text(preset.label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("preset_${preset.name.lowercase(Locale.ROOT)}")
                )
            }
        }

        val cfg = settings.rankingConfig
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Fuzzy Typo Recovery",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Damerau–Levenshtein edit-distance matching",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = cfg.enableFuzzyMatching,
                onCheckedChange = { enabled -> onUpdateRankingConfig { it.copy(enableFuzzyMatching = enabled) } },
                modifier = Modifier.testTag("fuzzy_matching_switch")
            )
        }

        WeightSlider(
            label = "BM25F Lexical Weight",
            value = cfg.bm25fWeight,
            range = 0f..2.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(bm25fWeight = v) } }
        )
        WeightSlider(
            label = "RRF Consensus Weight",
            value = cfg.rrfWeight,
            range = 0f..3.0f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(rrfWeight = v) } }
        )
        WeightSlider(
            label = "Freshness Recency Decay",
            value = cfg.freshnessWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(freshnessWeight = v) } }
        )
        WeightSlider(
            label = "Query Coverage (AND-ness)",
            value = cfg.coverageBoost,
            range = 0f..2.0f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(coverageBoost = v) } }
        )
        WeightSlider(
            label = "Min-Span Proximity",
            value = cfg.proximityWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(proximityWeight = v) } }
        )
        WeightSlider(
            label = "Exact Phrase Boost",
            value = cfg.phraseBoost,
            range = 0f..2.0f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(phraseBoost = v) } }
        )
        WeightSlider(
            label = "MMR Domain Diversity Penalty",
            value = cfg.diversityPenalty,
            range = 0f..0.75f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(diversityPenalty = v) } }
        )
        WeightSlider(
            label = "Shingle Dedup Threshold",
            value = cfg.shingleThreshold,
            range = 0.55f..0.95f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(shingleThreshold = v) } }
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 3B: TREC-7 Retrieval Model Weights
        Text(
            text = "TREC-7 Retrieval Models",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        WeightSlider(
            label = "HMM Lang Model (BBN / 21)",
            value = cfg.hmmLanguageModelWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(hmmLanguageModelWeight = v) } }
        )
        WeightSlider(
            label = "Hybrid Char N-Gram (JHU)",
            value = cfg.hybridNgramWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(hybridNgramWeight = v) } }
        )
        WeightSlider(
            label = "INQUERY Pivoted Belief",
            value = cfg.inqueryBeliefWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(inqueryBeliefWeight = v) } }
        )
        WeightSlider(
            label = "Two-Stage PRF (SNU)",
            value = cfg.twoStagePrfWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(twoStagePrfWeight = v) } }
        )
        WeightSlider(
            label = "Spreading Activation (PIRCS)",
            value = cfg.spreadingActivationWeight,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdateRankingConfig { it.copy(spreadingActivationWeight = v) } }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Phonetic + N-Gram Resilience",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Double-Metaphone matching for SDR, OCR & cognates",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = cfg.enablePhoneticMode,
                onCheckedChange = { enabled -> onUpdateRankingConfig { it.copy(enablePhoneticMode = enabled) } },
                modifier = Modifier.testTag("phonetic_mode_switch")
            )
        }
        if (cfg.enablePhoneticMode) {
            WeightSlider(
                label = "Phonetic Resilience Weight",
                value = cfg.phoneticResilienceWeight,
                range = 0f..1.5f,
                onValueChange = { v -> onUpdateRankingConfig { it.copy(phoneticResilienceWeight = v) } }
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 3.5: Algorithmic Extraction Tuning
        val ext = settings.extractionConfig
        SectionTitle(icon = Icons.Filled.Hub, title = stringResource(R.string.label_algorithmic_extraction))

        WeightSlider(
            label = "LexRank Summary Sentences",
            value = ext.maxSummarySentences.toFloat(),
            range = 2f..5f,
            onValueChange = { v -> onUpdateExtractionConfig { it.copy(maxSummarySentences = v.roundToInt()) } }
        )
        WeightSlider(
            label = "TextRank Co-Occurrence Window",
            value = ext.textRankWindowSize.toFloat(),
            range = 2f..6f,
            onValueChange = { v -> onUpdateExtractionConfig { it.copy(textRankWindowSize = v.roundToInt()) } }
        )
        WeightSlider(
            label = "TF-IDF Cluster Cosine Threshold",
            value = ext.clusterSimilarityThreshold,
            range = 0.08f..0.40f,
            onValueChange = { v -> onUpdateExtractionConfig { it.copy(clusterSimilarityThreshold = v) } }
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 4A: Boosted Trusted Domains Manager
        SectionTitle(icon = Icons.Filled.TrendingUp, title = "${stringResource(R.string.label_boosted_domains)} (${boostedDomains.size})")

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = boostDraft,
                onValueChange = { boostDraft = it },
                singleLine = true,
                placeholder = { Text("arxiv.org") },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("add_boost_domain_input")
            )
            Button(
                onClick = {
                    if (boostDraft.isNotBlank()) {
                        onAddBoostedDomain(boostDraft)
                        boostDraft = ""
                    }
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                modifier = Modifier.testTag("add_boost_domain_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add_domain))
            }
        }

        if (boostedDomains.isEmpty()) {
            Text(
                text = "No boosted domains yet. Tap Boost on any result card to apply a ×1.35 trusted-source score multiplier.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                boostedDomains.forEach { entity ->
                    InputChip(
                        selected = true,
                        onClick = { onRemoveBoostedDomain(entity.domain) },
                        label = {
                            Text(
                                text = "${entity.domain} ×1.35",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Unboost ${entity.domain}",
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f))
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 4B: Blocked Domains Manager
        SectionTitle(icon = Icons.Filled.Block, title = "${stringResource(R.string.label_blocked_domains)} (${blockedDomains.size})")

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = blockDraft,
                onValueChange = { blockDraft = it },
                singleLine = true,
                placeholder = { Text("spam-site.com") },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("add_block_domain_input")
            )
            Button(
                onClick = {
                    if (blockDraft.isNotBlank()) {
                        onAddBlockedDomain(blockDraft)
                        blockDraft = ""
                    }
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                modifier = Modifier.testTag("add_block_domain_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add_domain))
            }
        }

        if (blockedDomains.isEmpty()) {
            Text(
                text = "No blocked domains yet. Tap Block on any result card to filter it permanently.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                blockedDomains.forEach { entity ->
                    InputChip(
                        selected = false,
                        onClick = { onRemoveBlockedDomain(entity.domain) },
                        label = {
                            Text(
                                text = entity.domain,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily
                            )
                        },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Unblock ${entity.domain}",
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SectionTitle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}

@Composable
private fun WeightSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = String.format(Locale.US, "%.2f", value),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}
