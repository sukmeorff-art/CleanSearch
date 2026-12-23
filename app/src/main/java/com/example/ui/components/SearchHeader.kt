package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.search.data.local.HistoryEntity
import com.example.search.data.network.DetectedUrlQuery
import com.example.search.engine.AutocompleteKind
import com.example.search.engine.OperatorProfile
import com.example.search.engine.OperatorProfiles
import com.example.search.engine.ParsedQuery
import com.example.search.engine.SearchMode
import com.example.ui.theme.MonoFontFamily

@Composable
fun SearchHeader(
    query: String,
    parsedQuery: ParsedQuery,
    mode: SearchMode,
    isDarkTheme: Boolean,
    isDemoMode: Boolean,
    bookmarkCount: Int,
    recentHistory: List<HistoryEntity>,
    showFiltersButton: Boolean,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmitSearch: () -> Unit,
    onSelectMode: (SearchMode) -> Unit,
    onLaunchDemo: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenFilters: () -> Unit,
    onToggleTheme: () -> Unit,
    onSelectHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    detectedDirectUrl: DetectedUrlQuery? = null,
    onFetchDirectUrl: () -> Unit = {},
    onSearchUpstreamInstead: () -> Unit = {},
    onOpenOperators: () -> Unit = {},
    onRemoveOperator: (String) -> Unit = {},
    customOperatorProfiles: List<OperatorProfile> = emptyList(),
    modifier: Modifier = Modifier
) {
    val keyboard = LocalSoftwareKeyboardController.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        // Brand & Quick Action Top Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_app_icon_1796253133927),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                )
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "BM25F · HMM · N-Gram · RRF",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        keyboard?.hide()
                        onLaunchDemo()
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isDemoMode) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (isDemoMode) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    ),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("demo_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Science,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.action_demo),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                IconButton(
                    onClick = onOpenBookmarks,
                    modifier = Modifier.testTag("bookmarks_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (bookmarkCount > 0) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ) {
                                    Text(bookmarkCount.coerceAtMost(99).toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bookmark,
                            contentDescription = stringResource(R.string.action_bookmarks),
                            tint = if (bookmarkCount > 0) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                IconButton(
                    onClick = onToggleTheme,
                    modifier = Modifier.testTag("theme_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = stringResource(R.string.cd_toggle_theme),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (showFiltersButton) {
                    IconButton(
                        onClick = onOpenFilters,
                        modifier = Modifier.testTag("open_filters_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = stringResource(R.string.cd_open_filters),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search Input Bar
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = {
                Text(
                    text = stringResource(R.string.search_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotEmpty()) {
                        IconButton(
                            onClick = onClearQuery,
                            modifier = Modifier.testTag("clear_query_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_clear_query),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = {
                            keyboard?.hide()
                            onSubmitSearch()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .height(36.dp)
                            .testTag("search_submit_button")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = "Go",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    onSubmitSearch()
                }
            ),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_input_field")
        )

        // Inline Autocomplete Strip (History + Operator Profiles + Tokens)
        if (query.isNotBlank() && detectedDirectUrl == null) {
            val suggestions = androidx.compose.runtime.remember(query, recentHistory, customOperatorProfiles) {
                OperatorProfiles.buildAutocomplete(
                    currentInput = query,
                    recentHistory = recentHistory.map { it.query },
                    customProfiles = customOperatorProfiles,
                    maxItems = 7
                )
            }
            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    suggestions.forEach { sug ->
                        val bg = when (sug.kind) {
                            AutocompleteKind.HISTORY -> MaterialTheme.colorScheme.surfaceVariant
                            AutocompleteKind.PROFILE -> MaterialTheme.colorScheme.secondaryContainer
                            AutocompleteKind.OPERATOR -> MaterialTheme.colorScheme.primaryContainer
                        }
                        val fg = when (sug.kind) {
                            AutocompleteKind.HISTORY -> MaterialTheme.colorScheme.onSurfaceVariant
                            AutocompleteKind.PROFILE -> MaterialTheme.colorScheme.onSecondaryContainer
                            AutocompleteKind.OPERATOR -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        Surface(
                            shape = CircleShape,
                            color = bg,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onQueryChange(sug.insertText) }
                                .testTag("autocomplete_chip_${sug.kind.name.lowercase()}")
                        ) {
                            Text(
                                text = when (sug.kind) {
                                    AutocompleteKind.PROFILE -> "★ ${sug.label}"
                                    else -> sug.label
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = if (sug.kind == AutocompleteKind.OPERATOR) MonoFontFamily else null,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        // Direct Any-URL Detection Strip
        if (detectedDirectUrl != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = {
                        keyboard?.hide()
                        onFetchDirectUrl()
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("direct_url_fetch_chip")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Language,
                            contentDescription = "Direct URL search",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (detectedDirectUrl.inPageQuery.isNotBlank()) {
                                "Search inside ${detectedDirectUrl.displayHost}"
                            } else {
                                "Fetch & Search ${detectedDirectUrl.displayHost}"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    onClick = {
                        keyboard?.hide()
                        onSearchUpstreamInstead()
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("direct_url_upstream_chip")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = "Search Upstream",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Search Mode Selector Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModePill(
                label = stringResource(R.string.mode_web),
                icon = Icons.Filled.Public,
                selected = mode == SearchMode.WEB,
                onClick = { onSelectMode(SearchMode.WEB) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_tab_web")
            )
            ModePill(
                label = stringResource(R.string.mode_documents),
                icon = Icons.Filled.Description,
                selected = mode == SearchMode.DOCUMENTS,
                onClick = { onSelectMode(SearchMode.DOCUMENTS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_tab_docs")
            )
            ModePill(
                label = stringResource(R.string.mode_images),
                icon = Icons.Filled.Image,
                selected = mode == SearchMode.IMAGES,
                onClick = { onSelectMode(SearchMode.IMAGES) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_tab_images")
            )
            Surface(
                onClick = onOpenOperators,
                shape = RoundedCornerShape(11.dp),
                color = if (parsedQuery.hasAnyOperators) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (parsedQuery.hasAnyOperators) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.outline
                    }
                ),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("open_operators_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = "Open search operators builder",
                        tint = if (parsedQuery.hasAnyOperators) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Ops",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (parsedQuery.hasAnyOperators) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        // Parsed Active Query Operators Preview Strip (tap any badge to remove)
        if (parsedQuery.hasAnyOperators) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                parsedQuery.networkScopes.forEach { scope ->
                    OperatorBadge(
                        text = "net:$scope",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("net:$scope") }
                    )
                }
                parsedQuery.onionVersionFilter?.let { ver ->
                    OperatorBadge(
                        text = "onion:$ver",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("onion:$ver") }
                    )
                }
                if (parsedQuery.primarySourceOnly) {
                    OperatorBadge(
                        text = "source:primary",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("source:primary") }
                    )
                }
                parsedQuery.exactPhrases.forEach { phrase ->
                    OperatorBadge(
                        text = "\"$phrase\"",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.secondary,
                        onRemove = { onRemoveOperator("\"$phrase\"") }
                    )
                }
                parsedQuery.includeSites.forEach { site ->
                    OperatorBadge(
                        text = "site:$site",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                        onRemove = { onRemoveOperator("site:$site") }
                    )
                }
                parsedQuery.includeTlds.forEach { tld ->
                    OperatorBadge(
                        text = "tld:$tld",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                        onRemove = { onRemoveOperator("tld:$tld") }
                    )
                }
                parsedQuery.inTitleTerms.forEach { term ->
                    val token = if (term.contains(' ')) "intitle:\"$term\"" else "intitle:$term"
                    OperatorBadge(
                        text = token,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                        onRemove = { onRemoveOperator(token) }
                    )
                }
                parsedQuery.inUrlTerms.forEach { term ->
                    OperatorBadge(
                        text = "inurl:$term",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                        onRemove = { onRemoveOperator("inurl:$term") }
                    )
                }
                parsedQuery.inTextTerms.forEach { term ->
                    val token = if (term.contains(' ')) "intext:\"$term\"" else "intext:$term"
                    OperatorBadge(
                        text = token,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                        onRemove = { onRemoveOperator(token) }
                    )
                }
                parsedQuery.proximityClauses.forEach { clause ->
                    val token = "${clause.termA} AROUND(${clause.maxDistance}) ${clause.termB}"
                    OperatorBadge(
                        text = token,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.secondary,
                        onRemove = { onRemoveOperator("AROUND(${clause.maxDistance})") }
                    )
                }
                parsedQuery.orGroups.forEach { group ->
                    OperatorBadge(
                        text = "(${group.joinToString(" OR ")})",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.secondary
                    )
                }
                parsedQuery.afterYear?.let { yr ->
                    OperatorBadge(
                        text = "after:$yr",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("after:$yr") }
                    )
                }
                parsedQuery.beforeYear?.let { yr ->
                    OperatorBadge(
                        text = "before:$yr",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("before:$yr") }
                    )
                }
                parsedQuery.fileTypes.forEach { ft ->
                    OperatorBadge(
                        text = "filetype:$ft",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("filetype:$ft") }
                    )
                }
                parsedQuery.mimeFilters.forEach { mime ->
                    OperatorBadge(
                        text = "mime:$mime",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary,
                        onRemove = { onRemoveOperator("mime:$mime") }
                    )
                }
                parsedQuery.languageHint?.let { lang ->
                    OperatorBadge(
                        text = "lang:$lang",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onRemove = { onRemoveOperator("lang:$lang") }
                    )
                }
                parsedQuery.indexHints.forEach { idx ->
                    OperatorBadge(
                        text = "index:$idx",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onRemove = { onRemoveOperator("index:$idx") }
                    )
                }
                parsedQuery.excludeSites.forEach { site ->
                    OperatorBadge(
                        text = "-site:$site",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error,
                        onRemove = { onRemoveOperator("-site:$site") }
                    )
                }
                parsedQuery.excludeTlds.forEach { tld ->
                    OperatorBadge(
                        text = "-tld:$tld",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error,
                        onRemove = { onRemoveOperator("-tld:$tld") }
                    )
                }
                parsedQuery.excludeTitleTerms.forEach { term ->
                    val token = if (term.contains(' ')) "-intitle:\"$term\"" else "-intitle:$term"
                    OperatorBadge(
                        text = token,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error,
                        onRemove = { onRemoveOperator(token) }
                    )
                }
                parsedQuery.excludeUrlTerms.forEach { term ->
                    val token = if (term.contains(' ')) "-inurl:\"$term\"" else "-inurl:$term"
                    OperatorBadge(
                        text = token,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error,
                        onRemove = { onRemoveOperator(token) }
                    )
                }
                parsedQuery.excludeTextTerms.forEach { term ->
                    val token = if (term.contains(' ')) "-intext:\"$term\"" else "-intext:$term"
                    OperatorBadge(
                        text = token,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error,
                        onRemove = { onRemoveOperator(token) }
                    )
                }
                parsedQuery.excludedTerms.forEach { term ->
                    OperatorBadge(
                        text = "-$term",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error,
                        onRemove = { onRemoveOperator("-$term") }
                    )
                }
            }
        }

        // Recent Search History Chips (Last 10)
        if (recentHistory.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = stringResource(R.string.label_recent_queries),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                recentHistory.forEach { entry ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                keyboard?.hide()
                                onSelectHistory(entry.query)
                            }
                            .testTag("history_chip")
                    ) {
                        Text(
                            text = entry.query,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                TextButton(
                    onClick = onClearHistory,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("clear_history_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_clear_history),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = modifier.height(40.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun OperatorBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    onRemove: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = containerColor,
        modifier = if (onRemove != null) {
            Modifier
                .clip(RoundedCornerShape(7.dp))
                .clickable(onClick = onRemove)
        } else {
            Modifier
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = MonoFontFamily,
                color = contentColor
            )
            if (onRemove != null) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Remove $text",
                    tint = contentColor,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}
