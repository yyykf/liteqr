package site.code4j.liteqr.ui.sheet

import android.content.Context
import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import site.code4j.liteqr.R
import site.code4j.liteqr.content.QrContent
import site.code4j.liteqr.history.HistoryCardContent
import site.code4j.liteqr.history.HistoryItem
import site.code4j.liteqr.ui.state.ResultSheetState
import site.code4j.liteqr.ui.state.ScannerViewModel
import site.code4j.liteqr.ui.theme.LocalCautionColors
import site.code4j.liteqr.ui.util.TimeFormatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class NoticeLevel {
    DANGER,
    CAUTION,
    INFO,
}

private data class NoticeBanner(
    val level: NoticeLevel,
    val message: String,
)

private data class CopyButtonState(
    val label: String,
    val isCopied: Boolean,
    val trigger: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultBottomSheet(
    sheetState: ResultSheetState,
    isOverDarkViewfinder: Boolean,
    onDismiss: () -> Unit,
    onPrimaryAction: (QrContent) -> Unit,
    onOpenWifiSettings: () -> Unit,
    onCopyText: (label: String, text: String, isSensitive: Boolean) -> Unit,
    onDeleteHistoryItem: (HistoryItem) -> Unit,
    onPickAnotherImage: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()
    val openedAtMs = when (sheetState) {
        ResultSheetState.DecodingImage -> 0L
        is ResultSheetState.Scanned -> sheetState.openedAtUptimeMs
        is ResultSheetState.HistorySummary -> sheetState.openedAtUptimeMs
        is ResultSheetState.ImageError -> sheetState.openedAtUptimeMs
    }

    val modalSheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden && openedAtMs > 0L) {
                SystemClock.uptimeMillis() - openedAtMs >= ScannerViewModel.ACCIDENTAL_TAP_GUARD_MS
            } else {
                true
            }
        },
    )

    // Smooth sheet collapse animation for manual button dismissals (matching swipe/scrim/back)
    val animatedDismiss: () -> Unit = {
        scope.launch {
            runCatching { modalSheetState.hide() }
            onDismiss()
        }
    }

    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp - 80).coerceAtLeast(320).dp

    // Keep white status-bar icons when rendered over the dark camera viewfinder even in system light theme
    val sheetProperties = remember(isOverDarkViewfinder, systemDark) {
        ModalBottomSheetProperties(
            shouldDismissOnBackPress = true,
            shouldDismissOnClickOutside = true,
            securePolicy = SecureFlagPolicy.Inherit,
            isAppearanceLightStatusBars = if (isOverDarkViewfinder) false else !systemDark,
            isAppearanceLightNavigationBars = !systemDark,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalSheetState,
        properties = sheetProperties,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .animateContentSize(animationSpec = tween(200))
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 16.dp),
            ) {
                when (sheetState) {
                    ResultSheetState.DecodingImage -> DecodingImageContent()
                    is ResultSheetState.ImageError -> ImageErrorContent(
                        state = sheetState,
                        onContinueScan = animatedDismiss,
                        onPickAnotherImage = onPickAnotherImage,
                    )
                    is ResultSheetState.Scanned -> ScannedContentBody(
                        state = sheetState,
                        onDismiss = animatedDismiss,
                        onPrimaryAction = onPrimaryAction,
                        onOpenWifiSettings = onOpenWifiSettings,
                        onCopyText = onCopyText,
                        onDeleteHistoryItem = { item ->
                            scope.launch {
                                runCatching { modalSheetState.hide() }
                                onDeleteHistoryItem(item)
                            }
                        },
                    )
                    is ResultSheetState.HistorySummary -> HistorySummaryContentBody(
                        state = sheetState,
                        onDismiss = animatedDismiss,
                        onOpenWifiSettings = onOpenWifiSettings,
                        onDeleteHistoryItem = { item ->
                            scope.launch {
                                runCatching { modalSheetState.hide() }
                                onDeleteHistoryItem(item)
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun guardTap(openedAtUptimeMs: Long, action: () -> Unit) {
    if (SystemClock.uptimeMillis() - openedAtUptimeMs >= ScannerViewModel.ACCIDENTAL_TAP_GUARD_MS) {
        action()
    }
}

@Composable
private fun rememberCopyButtonState(
    defaultLabel: String,
    openedAtUptimeMs: Long,
    onCopy: () -> Unit,
): CopyButtonState {
    var copied by remember(defaultLabel) { mutableStateOf(false) }
    val copiedLabel = stringResource(R.string.sheet_action_copied)
    val scope = rememberCoroutineScope()
    val trigger = {
        guardTap(openedAtUptimeMs) {
            onCopy()
            copied = true
            scope.launch {
                delay(1500L)
                copied = false
            }
        }
    }
    return CopyButtonState(
        label = if (copied) copiedLabel else defaultLabel,
        isCopied = copied,
        trigger = trigger,
    )
}

@Composable
private fun DecodingImageContent() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            strokeWidth = 2.5.dp,
        )
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = stringResource(R.string.sheet_decoding_image),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ImageErrorContent(
    state: ResultSheetState.ImageError,
    onContinueScan: () -> Unit,
    onPickAnotherImage: () -> Unit,
) {
    CardHeader(
        iconRes = R.drawable.ic_image_search,
        typeLabel = stringResource(R.string.sheet_image_type),
        title = stringResource(
            if (state.unreadable) R.string.sheet_image_unreadable_title else R.string.sheet_image_no_qr_title,
        ),
        subtitle = null,
        isDanger = false,
        trailingAction = null,
    )
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = stringResource(
            if (state.unreadable) R.string.sheet_image_unreadable_desc else R.string.sheet_image_no_qr_desc,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(20.dp))
    Button(
        onClick = { guardTap(state.openedAtUptimeMs, onContinueScan) },
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
    ) {
        Text(text = stringResource(R.string.sheet_action_scan_again), style = MaterialTheme.typography.labelLarge)
    }
    Spacer(modifier = Modifier.height(12.dp))
    FilledTonalButton(
        onClick = { guardTap(state.openedAtUptimeMs, onPickAnotherImage) },
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Text(text = stringResource(R.string.sheet_action_pick_another), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ColumnScope.ScannedContentBody(
    state: ResultSheetState.Scanned,
    onDismiss: () -> Unit,
    onPrimaryAction: (QrContent) -> Unit,
    onOpenWifiSettings: () -> Unit,
    onCopyText: (label: String, text: String, isSensitive: Boolean) -> Unit,
    onDeleteHistoryItem: (HistoryItem) -> Unit,
) {
    val context = LocalContext.current
    val content = state.content
    val dismissLabel = stringResource(
        if (state.fromHistory) R.string.sheet_action_close else R.string.sheet_action_scan_again,
    )
    val historyTimestamp = state.historyItem?.takeIf { state.fromHistory }?.let {
        stringResource(R.string.sheet_scanned_at, TimeFormatters.formatDetailTimestamp(context, it.scannedAtMillis))
    }
    val deleteIcon: (@Composable () -> Unit)? = state.historyItem?.takeIf { state.fromHistory }?.let { item ->
        {
            IconButton(onClick = { guardTap(state.openedAtUptimeMs) { onDeleteHistoryItem(item) } }) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.sheet_cd_delete_history),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }

    var rawExpanded by remember(content.rawValue) { mutableStateOf(false) }
    var secretVisible by remember(content.rawValue) { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(scrollState),
    ) {
        when (content) {
            is QrContent.Fido -> {
                CardHeader(
                    iconRes = R.drawable.ic_passkey,
                    typeLabel = stringResource(R.string.sheet_fido_type),
                    title = stringResource(R.string.sheet_fido_title),
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    if (!rawExpanded) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = content.payloadPreview,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { rawExpanded = true }) {
                                Text(text = stringResource(R.string.sheet_action_view_raw))
                            }
                        }
                    } else {
                        SelectionContainer {
                            Text(
                                text = content.rawValue,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            TextButton(onClick = { rawExpanded = false }) {
                                Text(text = stringResource(R.string.sheet_action_collapse))
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_multi_qr_notice, state.multiQrCount),
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.noAppFound) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_fido_no_gms),
                        ),
                    )
                } else {
                    if (state.fromHistory && state.historyItem != null) {
                        val rel = TimeFormatters.formatRelativeAge(context, state.historyItem.scannedAtMillis)
                        NoticeRow(
                            NoticeBanner(
                                NoticeLevel.CAUTION,
                                stringResource(R.string.sheet_fido_history_stale, rel),
                            ),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_fido_info),
                        ),
                    )
                }
            }

            is QrContent.WebUrl -> {
                val typeLabel = stringResource(
                    if (content.isHttpUnencrypted) R.string.sheet_url_type_http else R.string.sheet_url_type,
                )
                val nonDefaultPort = content.port?.takeUnless {
                    (content.scheme == "http" && it == 80) || (content.scheme == "https" && it == 443)
                }
                CardHeaderWithCustomTitle(
                    iconRes = R.drawable.ic_language,
                    typeLabel = typeLabel,
                    titleContent = {
                        TailPreservingHostTitle(
                            host = content.asciiHost,
                            portSuffix = nonDefaultPort?.let { ":$it" },
                        )
                    },
                    subtitle = listOfNotNull(
                        content.unicodeHost?.let { stringResource(R.string.sheet_url_unicode_host, it) },
                        historyTimestamp,
                    ).joinToString(" · ").ifBlank { null },
                    isDanger = false,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    val highlighted = buildHighlightedUrlText(
                        normalizedUrl = content.normalizedUrl,
                        asciiHost = content.asciiHost,
                        highlightColor = MaterialTheme.colorScheme.onSurface,
                        mutedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ExpandableAnnotatedText(
                        text = highlighted,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        collapsedMaxLines = 3,
                        expanded = rawExpanded,
                        onToggleExpanded = { rawExpanded = !rawExpanded },
                    )
                }
                val banners = buildWebUrlBanners(context, content, state.multiQrCount, state.noAppFound)
                if (banners.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    banners.forEachIndexed { idx, banner ->
                        if (idx > 0) Spacer(modifier = Modifier.height(8.dp))
                        NoticeRow(banner)
                    }
                }
            }

            is QrContent.Otp -> {
                val serviceTitle = when {
                    content.isMigration -> stringResource(R.string.sheet_otp_migration_title)
                    !content.issuer.isNullOrBlank() -> content.issuer
                    else -> stringResource(R.string.sheet_otp_unknown_service)
                }
                val otpParamSummary = if (content.isMigration) {
                    null
                } else {
                    formatOtpParamSummary(content.effectiveOtpType, content.digits ?: 6, content.period ?: 30)
                }
                CardHeader(
                    iconRes = R.drawable.ic_encrypted,
                    typeLabel = stringResource(R.string.sheet_otp_type),
                    title = serviceTitle,
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (!content.isMigration) {
                    val otpClipLabel = stringResource(R.string.clip_label_otp_uri)
                    val copyFullState = rememberCopyButtonState(
                        defaultLabel = stringResource(R.string.sheet_otp_copy_full_uri),
                        openedAtUptimeMs = state.openedAtUptimeMs,
                    ) {
                        onCopyText(otpClipLabel, content.rawValue, true)
                    }
                    ContentBox {
                        content.account?.let {
                            KeyValueRow(label = stringResource(R.string.sheet_otp_label_account), value = it)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        otpParamSummary?.let {
                            KeyValueRow(label = stringResource(R.string.sheet_otp_label_type), value = it)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        val secret = content.secret.orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.sheet_otp_label_secret),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(80.dp),
                            )
                            Text(
                                text = if (secretVisible) groupByFour(secret) else "•••• •••• •••• ••••",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { secretVisible = !secretVisible }) {
                                Icon(
                                    painter = painterResource(
                                        if (secretVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                                    ),
                                    contentDescription = stringResource(
                                        if (secretVisible) R.string.sheet_otp_cd_hide_secret else R.string.sheet_otp_cd_show_secret,
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            TextButton(onClick = copyFullState.trigger) {
                                Text(text = copyFullState.label)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_multi_qr_notice, state.multiQrCount),
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.noAppFound) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_otp_no_app),
                        ),
                    )
                } else {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.CAUTION,
                            stringResource(R.string.sheet_otp_caution),
                        ),
                    )
                }
            }

            is QrContent.Wifi -> {
                val ssidClipLabel = stringResource(R.string.clip_label_wifi_ssid)
                val copySsidState = rememberCopyButtonState(
                    defaultLabel = stringResource(R.string.sheet_action_copy_ssid),
                    openedAtUptimeMs = state.openedAtUptimeMs,
                ) {
                    onCopyText(ssidClipLabel, content.ssid, false)
                }
                val wifiTrailing: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (copySsidState.isCopied) {
                            Text(
                                text = copySsidState.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        } else {
                            IconButton(onClick = copySsidState.trigger) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_content_copy),
                                    contentDescription = stringResource(R.string.sheet_wifi_cd_copy_ssid),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        deleteIcon?.invoke()
                    }
                }
                CardHeader(
                    iconRes = R.drawable.ic_wifi,
                    typeLabel = stringResource(
                        if (content.isOpen) R.string.sheet_wifi_type_open else R.string.sheet_wifi_type,
                    ),
                    title = content.ssid,
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = wifiTrailing,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    KeyValueRow(
                        label = stringResource(R.string.sheet_wifi_label_security),
                        value = wifiSecurityLabel(content.security),
                    )
                    if (!content.isOpen) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val pwd = content.password.orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.sheet_wifi_label_password),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(80.dp),
                            )
                            Text(
                                text = if (secretVisible) pwd else "•".repeat(pwd.length.coerceIn(8, 16)),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { secretVisible = !secretVisible }) {
                                Icon(
                                    painter = painterResource(
                                        if (secretVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                                    ),
                                    contentDescription = stringResource(
                                        if (secretVisible) R.string.sheet_wifi_cd_hide_password else R.string.sheet_wifi_cd_show_password,
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (content.isHidden) {
                        Spacer(modifier = Modifier.height(8.dp))
                        KeyValueRow(
                            label = stringResource(R.string.sheet_wifi_label_hidden),
                            value = stringResource(R.string.sheet_wifi_hidden_yes),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_multi_qr_notice, state.multiQrCount),
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (content.isOpen) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.CAUTION,
                            stringResource(R.string.sheet_wifi_open_caution),
                        ),
                    )
                } else {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_wifi_secured_info),
                        ),
                    )
                }
            }

            is QrContent.AppLink -> {
                val appLinkTitle = when (content.kind) {
                    QrContent.AppLinkKind.GEO -> stringResource(R.string.sheet_app_link_geo_title, content.targetLabel)
                    QrContent.AppLinkKind.GENERIC -> stringResource(R.string.sheet_app_link_generic_title, content.scheme)
                    else -> content.targetLabel
                }
                CardHeader(
                    iconRes = R.drawable.ic_open_in_new,
                    typeLabel = stringResource(R.string.sheet_app_link_type),
                    title = appLinkTitle,
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    ExpandablePlainText(
                        text = content.rawValue,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        collapsedMaxLines = 3,
                        expanded = rawExpanded,
                        onToggleExpanded = { rawExpanded = !rawExpanded },
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_multi_qr_notice, state.multiQrCount),
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.noAppFound) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_app_link_no_app),
                        ),
                    )
                } else {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_app_link_info, content.scheme),
                        ),
                    )
                }
            }

            is QrContent.Dangerous -> {
                CardHeader(
                    iconRes = R.drawable.ic_block,
                    typeLabel = stringResource(R.string.sheet_dangerous_type),
                    title = stringResource(R.string.sheet_dangerous_title, content.scheme),
                    subtitle = historyTimestamp,
                    isDanger = true,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    ExpandablePlainText(
                        text = content.rawValue,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        collapsedMaxLines = 6,
                        expanded = rawExpanded,
                        onToggleExpanded = { rawExpanded = !rawExpanded },
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                NoticeRow(
                    NoticeBanner(
                        NoticeLevel.DANGER,
                        stringResource(R.string.sheet_dangerous_desc, content.scheme),
                    ),
                )
            }

            is QrContent.PlainText -> {
                CardHeader(
                    iconRes = R.drawable.ic_notes,
                    typeLabel = pluralStringResource(
                        R.plurals.sheet_plain_text_type,
                        content.rawValue.length,
                        content.rawValue.length,
                    ),
                    title = null,
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    ExpandablePlainText(
                        text = content.rawValue,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        collapsedMaxLines = 8,
                        expanded = rawExpanded,
                        onToggleExpanded = { rawExpanded = !rawExpanded },
                    )
                }
                if (state.multiQrCount > 1) {
                    Spacer(modifier = Modifier.height(12.dp))
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            stringResource(R.string.sheet_multi_qr_notice, state.multiQrCount),
                        ),
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    ActionButtonsArea(
        state = state,
        dismissLabel = dismissLabel,
        onDismiss = { guardTap(state.openedAtUptimeMs, onDismiss) },
        onPrimaryAction = { guardTap(state.openedAtUptimeMs) { onPrimaryAction(content) } },
        onOpenWifiSettings = { guardTap(state.openedAtUptimeMs, onOpenWifiSettings) },
        onCopyText = onCopyText,
    )
}

@Composable
private fun ActionButtonsArea(
    state: ResultSheetState.Scanned,
    dismissLabel: String,
    onDismiss: () -> Unit,
    onPrimaryAction: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onCopyText: (label: String, text: String, isSensitive: Boolean) -> Unit,
) {
    val content = state.content
    val openedAt = state.openedAtUptimeMs
    val stackSecondary = LocalDensity.current.fontScale >= 1.35f

    when {
        // Dangerous scheme: NEVER show Filled primary button
        content is QrContent.Dangerous -> {
            val clipLabel = stringResource(R.string.clip_label_qr_content)
            val copyState = rememberCopyButtonState(stringResource(R.string.sheet_action_copy_content), openedAt) {
                onCopyText(clipLabel, content.rawValue, false)
            }
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = copyState.label,
                onLeftClick = copyState.trigger,
                rightLabel = dismissLabel,
                onRightClick = onDismiss,
            )
        }

        // PlainText: Filled copy + full-width Outlined dismiss
        content is QrContent.PlainText -> {
            val clipLabel = stringResource(R.string.clip_label_qr_text)
            val copyState = rememberCopyButtonState(stringResource(R.string.sheet_action_copy_text), openedAt) {
                onCopyText(clipLabel, content.rawValue, false)
            }
            Button(
                onClick = copyState.trigger,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(text = copyState.label, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = dismissLabel, style = MaterialTheme.typography.labelLarge)
            }
        }

        // In-place No-App fallback: promote Copy (keep Tonal without Filled if danger banner is present)
        state.noAppFound -> {
            val hasDangerBanner = content is QrContent.WebUrl && content.hasUserInfo
            val copyDefault = when (content) {
                is QrContent.Fido -> stringResource(R.string.sheet_action_copy_raw)
                is QrContent.Otp -> stringResource(R.string.sheet_action_copy_secret)
                else -> stringResource(R.string.sheet_action_copy_link)
            }
            val (copyPayload, sensitive) = when (content) {
                is QrContent.Fido -> content.rawValue to true
                is QrContent.Otp -> (content.secret ?: content.rawValue) to true
                else -> content.rawValue to false
            }
            val copyState = rememberCopyButtonState(copyDefault, openedAt) {
                onCopyText(copyDefault, copyPayload, sensitive)
            }
            if (hasDangerBanner) {
                SecondaryButtonsRow(
                    stack = stackSecondary,
                    leftLabel = copyState.label,
                    onLeftClick = copyState.trigger,
                    rightLabel = dismissLabel,
                    onRightClick = onDismiss,
                )
            } else {
                Button(
                    onClick = copyState.trigger,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(text = copyState.label, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(text = dismissLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // WebUrl with @ userinfo spoofing: demote primary to Tonal "Open anyway", NO Filled button
        content is QrContent.WebUrl && content.hasUserInfo -> {
            val clipLabel = stringResource(R.string.clip_label_web_link)
            val copyState = rememberCopyButtonState(stringResource(R.string.sheet_action_copy_link), openedAt) {
                onCopyText(clipLabel, content.rawValue, false)
            }
            FilledTonalButton(
                onClick = onPrimaryAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(text = stringResource(R.string.sheet_action_open_anyway), style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(12.dp))
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = copyState.label,
                onLeftClick = copyState.trigger,
                rightLabel = dismissLabel,
                onRightClick = onDismiss,
            )
        }

        // Wi-Fi secured vs open
        content is QrContent.Wifi -> {
            if (content.isOpen) {
                val ssidClipLabel = stringResource(R.string.clip_label_wifi_ssid)
                val copySsidState = rememberCopyButtonState(stringResource(R.string.sheet_action_copy_ssid), openedAt) {
                    onCopyText(ssidClipLabel, content.ssid, false)
                }
                Button(
                    onClick = onOpenWifiSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(text = stringResource(R.string.sheet_action_open_wifi_settings), style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryButtonsRow(
                    stack = stackSecondary,
                    leftLabel = copySsidState.label,
                    onLeftClick = copySsidState.trigger,
                    rightLabel = dismissLabel,
                    onRightClick = onDismiss,
                )
            } else {
                val pwdClipLabel = stringResource(R.string.clip_label_wifi_password)
                val copyPwdState = rememberCopyButtonState(stringResource(R.string.sheet_action_copy_password), openedAt) {
                    onCopyText(pwdClipLabel, content.password.orEmpty(), true)
                }
                Button(
                    onClick = copyPwdState.trigger,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(text = copyPwdState.label, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryButtonsRow(
                    stack = stackSecondary,
                    leftLabel = stringResource(R.string.sheet_action_wifi_settings_short),
                    onLeftClick = onOpenWifiSettings,
                    rightLabel = dismissLabel,
                    onRightClick = onDismiss,
                )
            }
        }

        // Standard actionable types: Fido, WebUrl, Otp, AppLink
        else -> {
            val primaryLabel = when (content) {
                is QrContent.Fido -> stringResource(R.string.sheet_action_authorize)
                is QrContent.WebUrl -> stringResource(R.string.sheet_action_open_link)
                is QrContent.Otp -> stringResource(
                    if (content.isMigration) R.string.sheet_action_open_authenticator else R.string.sheet_action_add_authenticator,
                )
                is QrContent.AppLink -> when (content.kind) {
                    QrContent.AppLinkKind.TEL -> stringResource(R.string.sheet_action_open_dialer)
                    QrContent.AppLinkKind.MAILTO -> stringResource(R.string.sheet_action_write_email)
                    QrContent.AppLinkKind.SMS -> stringResource(R.string.sheet_action_send_sms)
                    QrContent.AppLinkKind.GEO -> stringResource(R.string.sheet_action_open_maps)
                    QrContent.AppLinkKind.GENERIC -> stringResource(R.string.sheet_action_open_other_app)
                }
                else -> stringResource(R.string.sheet_action_open)
            }
            val copyDefault = when (content) {
                is QrContent.Fido -> stringResource(R.string.sheet_action_copy_raw)
                is QrContent.Otp -> stringResource(
                    if (content.isMigration) R.string.sheet_action_copy_raw else R.string.sheet_action_copy_secret,
                )
                else -> stringResource(R.string.sheet_action_copy_link)
            }
            val (copyPayload, sensitive) = when (content) {
                is QrContent.Fido -> content.rawValue to true
                is QrContent.Otp -> (content.secret ?: content.rawValue) to true
                else -> content.rawValue to false
            }
            val copyState = rememberCopyButtonState(copyDefault, openedAt) {
                onCopyText(copyDefault, copyPayload, sensitive)
            }
            Button(
                onClick = onPrimaryAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(text = primaryLabel, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(12.dp))
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = copyState.label,
                onLeftClick = copyState.trigger,
                rightLabel = dismissLabel,
                onRightClick = onDismiss,
            )
        }
    }
}

@Composable
private fun HistorySummaryContentBody(
    state: ResultSheetState.HistorySummary,
    onDismiss: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onDeleteHistoryItem: (HistoryItem) -> Unit,
) {
    val context = LocalContext.current
    val historyTimestamp = stringResource(
        R.string.sheet_scanned_at,
        TimeFormatters.formatDetailTimestamp(context, state.historyItem.scannedAtMillis),
    )
    val deleteIcon: @Composable () -> Unit = {
        IconButton(onClick = { guardTap(state.openedAtUptimeMs) { onDeleteHistoryItem(state.historyItem) } }) {
            Icon(
                painter = painterResource(R.drawable.ic_delete),
                contentDescription = stringResource(R.string.sheet_cd_delete_history),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
    val stackSecondary = LocalDensity.current.fontScale >= 1.35f

    when (val summary = state.summary) {
        is HistoryCardContent.FidoCleared -> {
            CardHeader(
                iconRes = R.drawable.ic_passkey,
                typeLabel = stringResource(R.string.sheet_fido_type),
                title = stringResource(R.string.sheet_fido_title),
                subtitle = historyTimestamp,
                isDanger = false,
                trailingAction = deleteIcon,
            )
            Spacer(modifier = Modifier.height(16.dp))
            NoticeRow(
                NoticeBanner(
                    NoticeLevel.INFO,
                    stringResource(R.string.sheet_fido_cleared_info),
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(
                onClick = { guardTap(state.openedAtUptimeMs, onDismiss) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = stringResource(R.string.sheet_action_close), style = MaterialTheme.typography.labelLarge)
            }
        }

        is HistoryCardContent.OtpSummary -> {
            val serviceTitle = when {
                summary.isMigration -> stringResource(R.string.sheet_otp_migration_title)
                !summary.issuer.isNullOrBlank() -> summary.issuer
                else -> stringResource(R.string.sheet_otp_unknown_service)
            }
            val paramText = if (summary.isMigration) {
                null
            } else if (!summary.otpType.isNullOrBlank()) {
                formatOtpParamSummary(summary.otpType.uppercase(), summary.digits ?: 6, summary.period ?: 30)
            } else {
                summary.legacyParamSummary
            }
            CardHeader(
                iconRes = R.drawable.ic_encrypted,
                typeLabel = stringResource(R.string.sheet_otp_type),
                title = serviceTitle,
                subtitle = historyTimestamp,
                isDanger = false,
                trailingAction = deleteIcon,
            )
            if (!summary.account.isNullOrBlank() || !paramText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    summary.account?.let {
                        KeyValueRow(label = stringResource(R.string.sheet_otp_label_account), value = it)
                        if (!paramText.isNullOrBlank()) Spacer(modifier = Modifier.height(8.dp))
                    }
                    paramText?.let {
                        KeyValueRow(label = stringResource(R.string.sheet_otp_label_type), value = it)
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            NoticeRow(
                NoticeBanner(
                    NoticeLevel.INFO,
                    stringResource(R.string.sheet_otp_history_redacted),
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(
                onClick = { guardTap(state.openedAtUptimeMs, onDismiss) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = stringResource(R.string.sheet_action_close), style = MaterialTheme.typography.labelLarge)
            }
        }

        is HistoryCardContent.WifiSummary -> {
            CardHeader(
                iconRes = R.drawable.ic_wifi,
                typeLabel = stringResource(
                    if (summary.isOpen) R.string.sheet_wifi_type_open else R.string.sheet_wifi_type,
                ),
                title = summary.ssid,
                subtitle = historyTimestamp,
                isDanger = false,
                trailingAction = deleteIcon,
            )
            Spacer(modifier = Modifier.height(16.dp))
            ContentBox {
                KeyValueRow(
                    label = stringResource(R.string.sheet_wifi_label_security),
                    value = wifiSecurityLabel(summary.security),
                )
                if (summary.isHidden) {
                    Spacer(modifier = Modifier.height(8.dp))
                    KeyValueRow(
                        label = stringResource(R.string.sheet_wifi_label_hidden),
                        value = stringResource(R.string.sheet_wifi_hidden_yes),
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            NoticeRow(
                NoticeBanner(
                    NoticeLevel.INFO,
                    stringResource(
                        if (summary.isOpen) R.string.sheet_wifi_history_open_info else R.string.sheet_wifi_history_redacted,
                    ),
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = stringResource(R.string.sheet_action_wifi_settings_short),
                onLeftClick = { guardTap(state.openedAtUptimeMs, onOpenWifiSettings) },
                rightLabel = stringResource(R.string.sheet_action_close),
                onRightClick = { guardTap(state.openedAtUptimeMs, onDismiss) },
            )
        }

        is HistoryCardContent.Full -> Unit
    }
}

@Composable
private fun formatOtpParamSummary(typeUpper: String, digits: Int, period: Int): String {
    return if (typeUpper == "TOTP") {
        stringResource(R.string.sheet_otp_param_totp, typeUpper, digits, period)
    } else {
        stringResource(R.string.sheet_otp_param_other, typeUpper, digits)
    }
}

@Composable
private fun wifiSecurityLabel(security: QrContent.WifiSecurity): String = when (security) {
    QrContent.WifiSecurity.WPA -> stringResource(R.string.sheet_wifi_security_wpa)
    QrContent.WifiSecurity.WPA3 -> stringResource(R.string.sheet_wifi_security_wpa3)
    QrContent.WifiSecurity.WEP -> stringResource(R.string.sheet_wifi_security_wep)
    QrContent.WifiSecurity.OPEN -> stringResource(R.string.sheet_wifi_security_open)
}

@Composable
private fun TailPreservingHostTitle(
    host: String,
    portSuffix: String?,
) {
    val style = MaterialTheme.typography.titleLarge
    val hostColor = MaterialTheme.colorScheme.onSurface
    val portColor = MaterialTheme.colorScheme.onSurfaceVariant
    val textMeasurer = rememberTextMeasurer()

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxWidthPx = constraints.maxWidth
        val fullAnnotated = remember(host, portSuffix, hostColor, portColor) {
            buildAnnotatedString {
                withStyle(SpanStyle(color = hostColor)) { append(host) }
                if (!portSuffix.isNullOrEmpty()) {
                    withStyle(SpanStyle(color = portColor)) { append(portSuffix) }
                }
            }
        }

        // Measure real layout width/fontScale; if > 3 lines, binary-search longest tail that fits in 3 lines
        val fitted = remember(fullAnnotated, maxWidthPx, style) {
            val fullMeasure = textMeasurer.measure(
                text = fullAnnotated,
                style = style,
                maxLines = 3,
                constraints = Constraints(maxWidth = maxWidthPx),
            )
            if (!fullMeasure.hasVisualOverflow) {
                fullAnnotated
            } else {
                val combined = host + portSuffix.orEmpty()
                var lo = 1
                var hi = combined.length
                var bestStart = combined.length
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    val candidateText = "…${combined.substring(mid)}"
                    val m = textMeasurer.measure(
                        text = AnnotatedString(candidateText),
                        style = style,
                        maxLines = 3,
                        constraints = Constraints(maxWidth = maxWidthPx),
                    )
                    if (!m.hasVisualOverflow) {
                        bestStart = mid
                        hi = mid - 1
                    } else {
                        lo = mid + 1
                    }
                }
                val suffix = combined.substring(bestStart.coerceAtMost(combined.length))
                val portLen = portSuffix?.length ?: 0
                buildAnnotatedString {
                    withStyle(SpanStyle(color = hostColor)) { append("…") }
                    if (portLen > 0 && suffix.length > portLen) {
                        withStyle(SpanStyle(color = hostColor)) {
                            append(suffix.substring(0, suffix.length - portLen))
                        }
                        withStyle(SpanStyle(color = portColor)) {
                            append(suffix.takeLast(portLen))
                        }
                    } else if (portLen > 0) {
                        withStyle(SpanStyle(color = portColor)) { append(suffix) }
                    } else {
                        withStyle(SpanStyle(color = hostColor)) { append(suffix) }
                    }
                }
            }
        }

        Text(
            text = fitted,
            style = style,
            maxLines = 3,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun ExpandableAnnotatedText(
    text: AnnotatedString,
    style: TextStyle,
    collapsedMaxLines: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    var hasOverflow by remember(text) { mutableStateOf(false) }

    SelectionContainer {
        Text(
            text = text,
            style = style,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layoutResult ->
                if (!expanded) {
                    hasOverflow = layoutResult.hasVisualOverflow
                }
            },
        )
    }
    if (hasOverflow || expanded) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            TextButton(onClick = onToggleExpanded) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.sheet_action_collapse else R.string.sheet_action_expand,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ExpandablePlainText(
    text: String,
    style: TextStyle,
    color: Color,
    collapsedMaxLines: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    var hasOverflow by remember(text) { mutableStateOf(false) }

    SelectionContainer {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedMaxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layoutResult ->
                if (!expanded) {
                    hasOverflow = layoutResult.hasVisualOverflow
                }
            },
        )
    }
    if (hasOverflow || expanded) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            TextButton(onClick = onToggleExpanded) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.sheet_action_collapse else R.string.sheet_action_expand,
                    ),
                )
            }
        }
    }
}

@Composable
private fun CardHeader(
    iconRes: Int,
    typeLabel: String,
    title: String?,
    subtitle: String?,
    isDanger: Boolean,
    trailingAction: (@Composable () -> Unit)?,
) {
    CardHeaderWithCustomTitle(
        iconRes = iconRes,
        typeLabel = typeLabel,
        titleContent = title?.takeIf { it.isNotBlank() }?.let { nonEmpty ->
            {
                Text(
                    text = nonEmpty,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        subtitle = subtitle,
        isDanger = isDanger,
        trailingAction = trailingAction,
    )
}

@Composable
private fun CardHeaderWithCustomTitle(
    iconRes: Int,
    typeLabel: String,
    titleContent: (@Composable () -> Unit)?,
    subtitle: String?,
    isDanger: Boolean,
    trailingAction: (@Composable () -> Unit)?,
) {
    val badgeBg = if (isDanger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val badgeFg = if (isDanger) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(badgeBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = badgeFg,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelLarge,
                color = if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            titleContent?.invoke()
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailingAction?.invoke()
    }
}

@Composable
private fun ContentBox(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(16.dp),
    ) {
        content()
    }
}

@Composable
private fun KeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(80.dp),
        )
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun NoticeRow(banner: NoticeBanner) {
    val cautionColors = LocalCautionColors.current
    val (bg, fg, iconRes) = when (banner.level) {
        NoticeLevel.DANGER -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            R.drawable.ic_warning,
        )
        NoticeLevel.CAUTION -> Triple(
            cautionColors.cautionContainer,
            cautionColors.onCautionContainer,
            R.drawable.ic_warning,
        )
        NoticeLevel.INFO -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.drawable.ic_info,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = fg,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = banner.message,
            style = MaterialTheme.typography.bodyMedium,
            color = fg,
        )
    }
}

@Composable
private fun SecondaryButtonsRow(
    stack: Boolean,
    leftLabel: String,
    onLeftClick: () -> Unit,
    rightLabel: String,
    onRightClick: () -> Unit,
) {
    if (stack) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = onLeftClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = leftLabel, style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onRightClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = rightLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(
                onClick = onLeftClick,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = leftLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onRightClick,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = rightLabel,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun buildWebUrlBanners(
    context: Context,
    url: QrContent.WebUrl,
    multiQrCount: Int,
    noAppFound: Boolean,
): List<NoticeBanner> {
    if (noAppFound) {
        return listOf(NoticeBanner(NoticeLevel.INFO, context.getString(R.string.sheet_url_no_browser)))
    }
    val list = mutableListOf<NoticeBanner>()
    if (url.hasUserInfo) {
        list += NoticeBanner(
            NoticeLevel.DANGER,
            context.getString(R.string.sheet_url_userinfo_danger, url.asciiHost),
        )
    }
    if (url.isIdn) {
        list += NoticeBanner(
            NoticeLevel.CAUTION,
            context.getString(R.string.sheet_url_idn_caution),
        )
    }
    if (url.isHttpUnencrypted) {
        list += NoticeBanner(
            NoticeLevel.CAUTION,
            context.getString(R.string.sheet_url_http_caution),
        )
    }
    if (url.isIpHost) {
        list += NoticeBanner(
            NoticeLevel.CAUTION,
            context.getString(R.string.sheet_url_ip_caution),
        )
    }
    val prioritized = list.take(2).toMutableList()
    if (multiQrCount > 1 && prioritized.size < 2) {
        prioritized += NoticeBanner(
            NoticeLevel.INFO,
            context.getString(R.string.sheet_multi_qr_notice, multiQrCount),
        )
    }
    return prioritized
}

private fun buildHighlightedUrlText(
    normalizedUrl: String,
    asciiHost: String,
    highlightColor: Color,
    mutedColor: Color,
) = buildAnnotatedString {
    val schemeEnd = normalizedUrl.indexOf("://")
    if (schemeEnd == -1) {
        withStyle(SpanStyle(color = highlightColor)) { append(normalizedUrl) }
        return@buildAnnotatedString
    }
    val authStart = schemeEnd + 3
    val authEnd = normalizedUrl.indexOfAny(charArrayOf('/', '?', '#'), startIndex = authStart)
        .let { if (it == -1) normalizedUrl.length else it }
    val authority = normalizedUrl.substring(authStart, authEnd)
    val atIdx = authority.lastIndexOf('@')
    val hostSearchStart = authStart + if (atIdx != -1) atIdx + 1 else 0
    val hostStart = normalizedUrl.indexOf(asciiHost, startIndex = hostSearchStart)
        .takeIf { it in hostSearchStart..authEnd }

    if (hostStart == null) {
        withStyle(SpanStyle(color = highlightColor)) { append(normalizedUrl) }
        return@buildAnnotatedString
    }
    val hostEnd = hostStart + asciiHost.length

    withStyle(SpanStyle(color = mutedColor)) {
        append(normalizedUrl.substring(0, hostStart))
    }
    withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.SemiBold)) {
        append(normalizedUrl.substring(hostStart, hostEnd))
    }
    withStyle(SpanStyle(color = mutedColor)) {
        append(normalizedUrl.substring(hostEnd))
    }
}

private fun groupByFour(secret: String): String {
    val clean = secret.replace(" ", "")
    return clean.chunked(4).joinToString(" ")
}
