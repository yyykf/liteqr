package site.code4j.liteqr.ui.history

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import site.code4j.liteqr.R
import site.code4j.liteqr.content.QrContent
import site.code4j.liteqr.content.QrContentParser
import site.code4j.liteqr.history.HistoryItem
import site.code4j.liteqr.history.HistoryKind
import site.code4j.liteqr.history.HistoryRepository
import site.code4j.liteqr.ui.components.ThreeCornerMark
import site.code4j.liteqr.ui.util.HistoryDateBucket
import site.code4j.liteqr.ui.util.TimeFormatters
import site.code4j.liteqr.util.HapticsHelper

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
    items: List<HistoryItem>,
    showClearDialog: Boolean,
    undoEventId: Long,
    hasPendingUndo: Boolean,
    onBack: () -> Unit,
    onItemClick: (HistoryItem) -> Unit,
    onDeleteItem: (HistoryItem) -> Unit,
    onUndoDelete: () -> Unit,
    onUndoDismissed: () -> Unit,
    onRequestClearAll: () -> Unit,
    onDismissClearAll: () -> Unit,
    onConfirmClearAll: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Recompute date buckets cleanly on resume (e.g. crossing midnight while app was backgrounded)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nowMillis = System.currentTimeMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(undoEventId, hasPendingUndo) {
        if (hasPendingUndo && undoEventId > 0L) {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = context.getString(R.string.history_deleted_snackbar),
                actionLabel = context.getString(R.string.action_undo),
                duration = SnackbarDuration.Long,
            )
            when (result) {
                SnackbarResult.ActionPerformed -> onUndoDelete()
                SnackbarResult.Dismissed -> onUndoDismissed()
            }
        }
    }

    val grouped = remember(items, nowMillis / 60_000L) {
        val map = linkedMapOf<HistoryDateBucket, MutableList<HistoryItem>>()
        for (bucket in HistoryDateBucket.entries) {
            map[bucket] = mutableListOf()
        }
        for (item in items) {
            map[TimeFormatters.bucketFor(item.scannedAtMillis, nowMillis)]?.add(item)
        }
        map.filterValues { it.isNotEmpty() }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.history_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.history_cd_back),
                        )
                    }
                },
                actions = {
                    if (items.isNotEmpty()) {
                        TextButton(onClick = onRequestClearAll) {
                            Text(
                                text = stringResource(R.string.history_action_clear),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = {
            // Scaffold already applies navigation bar insets to snackbarHost
            SnackbarHost(hostState = snackbarHostState)
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (items.isEmpty()) {
                HistoryEmptyState(onGoScan = onBack)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    grouped.forEach { (bucket, bucketItems) ->
                        stickyHeader(key = "header_${bucket.name}") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = stringResource(bucket.titleRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        items(
                            items = bucketItems,
                            key = { it.id },
                        ) { item ->
                            SwipeableHistoryRow(
                                modifier = Modifier.animateItem(),
                                item = item,
                                timeText = TimeFormatters.formatListItemTime(
                                    context = context,
                                    timestampMillis = item.scannedAtMillis,
                                    bucket = bucket,
                                    nowMillis = nowMillis,
                                ),
                                onClick = { onItemClick(item) },
                                onDelete = { onDeleteItem(item) },
                            )
                        }
                    }

                    item(key = "history_footer") {
                        Text(
                            text = stringResource(R.string.history_footer),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 20.dp, bottom = 12.dp),
                        )
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = onDismissClearAll,
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp),
                )
            },
            title = {
                Text(text = stringResource(R.string.history_clear_dialog_title))
            },
            text = {
                Text(
                    text = pluralStringResource(
                        R.plurals.history_clear_dialog_desc,
                        items.size,
                        items.size,
                    ),
                )
            },
            dismissButton = {
                TextButton(onClick = onDismissClearAll) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(onClick = onConfirmClearAll) {
                    Text(
                        text = stringResource(R.string.history_action_clear),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            shape = RoundedCornerShape(28.dp),
        )
    }
}

@Composable
private fun SwipeableHistoryRow(
    modifier: Modifier = Modifier,
    item: HistoryItem,
    timeText: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var thresholdTicked by remember(item.id) { mutableStateOf(false) }

    // Non-saveable state prevents LazyColumn from restoring EndToStart when an Undo re-inserts the same id
    val dismissState = remember(item.id) {
        SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            positionalThreshold = { totalDistance -> totalDistance * 0.40f },
        )
    }

    val crossed = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart
    LaunchedEffect(crossed) {
        if (crossed && !thresholdTicked) {
            thresholdTicked = true
            HapticsHelper.vibrateTick(context)
        } else if (!crossed) {
            thresholdTicked = false
        }
    }

    val deleteActionLabel = stringResource(R.string.action_delete)
    val (displayTitle, displaySubtitle) = localizedHistoryRowText(item)

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.fillMaxWidth(),
        enableDismissFromStartToEnd = false, // Never fight Android system edge-back gesture
        enableDismissFromEndToStart = true,
        onDismiss = { direction ->
            if (direction == SwipeToDismissBoxValue.EndToStart) {
                onDelete()
            }
        },
        backgroundContent = {
            val bgColor by animateColorAsState(
                targetValue = if (dismissState.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                animationSpec = tween(150),
                label = "swipeBg",
            )
            val iconScale by animateFloatAsState(
                targetValue = if (crossed) 1.0f else 0.8f,
                animationSpec = tween(150),
                label = "deleteScale",
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgColor)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .size(24.dp)
                        .scale(iconScale),
                )
            }
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .clickable(onClick = onClick)
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction(deleteActionLabel) {
                            onDelete()
                            true
                        },
                    )
                }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isDangerous = item.kind == HistoryKind.DANGEROUS
            val badgeBg = if (isDangerous) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
            val badgeFg = if (isDangerous) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconResForKind(item.kind)),
                    contentDescription = null,
                    tint = badgeFg,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        // StartEllipsis preserves the authoritative right-most domain suffix against phishing
                        overflow = if (item.kind == HistoryKind.WEB_URL) {
                            TextOverflow.StartEllipsis
                        } else {
                            TextOverflow.Ellipsis
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = displaySubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun localizedHistoryRowText(item: HistoryItem): Pair<String, String> {
    return when (item.kind) {
        HistoryKind.FIDO -> {
            val title = stringResource(R.string.history_fido_title)
            val subtitle = if (item.hasActiveFidoRaw) {
                item.secondarySubtitle
            } else {
                stringResource(R.string.history_original_cleared)
            }
            title to subtitle
        }
        HistoryKind.WEB_URL -> {
            val isUnencrypted = item.storedRaw?.startsWith("http://", ignoreCase = true) == true
            val cleanPath = item.secondarySubtitle.removePrefix("未加密 · ")
            val subtitle = if (isUnencrypted) {
                stringResource(R.string.history_unencrypted_prefix, cleanPath)
            } else {
                cleanPath
            }
            item.primaryTitle to subtitle
        }
        HistoryKind.OTP -> {
            val summary = remember(item.id, item.metaPayload) { HistoryRepository.decodeOtpSummary(item) }
            val title = when {
                summary.isMigration -> stringResource(R.string.sheet_otp_migration_title)
                !summary.issuer.isNullOrBlank() -> summary.issuer
                else -> stringResource(R.string.sheet_otp_type)
            }
            val subtitle = when {
                summary.isMigration -> stringResource(R.string.sheet_otp_migration_subtitle)
                !summary.account.isNullOrBlank() -> summary.account
                else -> formatOtpSummarySubtitle(summary) ?: stringResource(R.string.sheet_otp_type)
            }
            title to subtitle
        }
        HistoryKind.WIFI -> {
            val summary = remember(item.id, item.metaPayload) { HistoryRepository.decodeWifiSummary(item) }
            val secShort = when (summary.security) {
                QrContent.WifiSecurity.WPA -> "WPA"
                QrContent.WifiSecurity.WPA3 -> "WPA3"
                QrContent.WifiSecurity.WEP -> "WEP"
                QrContent.WifiSecurity.OPEN -> stringResource(R.string.history_wifi_open_short)
            }
            summary.ssid to stringResource(R.string.history_wifi_subtitle, secShort)
        }
        HistoryKind.APP_LINK -> {
            val parsed = remember(item.id, item.storedRaw) {
                item.storedRaw?.let { QrContentParser.parse(it) as? QrContent.AppLink }
            }
            val title = when (parsed?.kind) {
                QrContent.AppLinkKind.GEO -> stringResource(R.string.sheet_app_link_geo_title, parsed.targetLabel)
                QrContent.AppLinkKind.GENERIC -> stringResource(R.string.sheet_app_link_generic_title, parsed.scheme)
                else -> parsed?.targetLabel ?: item.primaryTitle
            }
            title to item.secondarySubtitle
        }
        HistoryKind.DANGEROUS -> {
            stringResource(R.string.history_dangerous_title) to item.secondarySubtitle
        }
        HistoryKind.PLAIN_TEXT -> {
            val rawLen = item.storedRaw?.length ?: item.primaryTitle.length
            val legacyCharSubtitle = Regex("^\\d+ 字$").matches(item.secondarySubtitle)
            val subtitle = if (item.secondarySubtitle.isBlank() || legacyCharSubtitle) {
                pluralStringResource(R.plurals.history_plain_text_chars, rawLen, rawLen)
            } else {
                item.secondarySubtitle
            }
            item.primaryTitle to subtitle
        }
    }
}

@Composable
private fun formatOtpSummarySubtitle(summary: site.code4j.liteqr.history.HistoryCardContent.OtpSummary): String? {
    if (summary.isMigration) return null
    val type = summary.otpType?.uppercase()
    if (type != null) {
        val digits = summary.digits ?: 6
        return if (type == "TOTP") {
            stringResource(R.string.sheet_otp_param_totp, type, digits, summary.period ?: 30)
        } else {
            stringResource(R.string.sheet_otp_param_other, type, digits)
        }
    }
    return summary.legacyParamSummary
}

@Composable
private fun HistoryEmptyState(onGoScan: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = 56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 280.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ThreeCornerMark(
                modifier = Modifier.size(72.dp),
                bracketColor = MaterialTheme.colorScheme.outlineVariant,
                dotColor = MaterialTheme.colorScheme.outlineVariant,
                strokeWidth = 3.dp,
                cornerRadius = 12.dp,
                dotDiameter = 6.dp,
                dotInset = 8.dp,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.history_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.history_empty_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            FilledTonalButton(
                onClick = onGoScan,
                modifier = Modifier.height(48.dp),
            ) {
                Text(text = stringResource(R.string.history_empty_action))
            }
        }
    }
}

private fun iconResForKind(kind: HistoryKind): Int = when (kind) {
    HistoryKind.FIDO -> R.drawable.ic_passkey
    HistoryKind.WEB_URL -> R.drawable.ic_language
    HistoryKind.OTP -> R.drawable.ic_encrypted
    HistoryKind.WIFI -> R.drawable.ic_wifi
    HistoryKind.APP_LINK -> R.drawable.ic_open_in_new
    HistoryKind.DANGEROUS -> R.drawable.ic_block
    HistoryKind.PLAIN_TEXT -> R.drawable.ic_notes
}
