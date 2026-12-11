package site.code4j.liteqr.ui.sheet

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
): Pair<String, () -> Unit> {
    var copied by remember(defaultLabel) { mutableStateOf(false) }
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
    return (if (copied) "已复制" else defaultLabel) to trigger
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
            text = "正在识别图片…",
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
        typeLabel = "图片识别",
        title = if (state.unreadable) "无法读取这张图片" else "未识别到二维码",
        subtitle = null,
        isDanger = false,
        trailingAction = null,
    )
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = if (state.unreadable) {
            "图片可能已损坏、来自离线云相册或访问授权已失效，请选择本机图片重试。"
        } else {
            "这张图片里没有找到二维码。二维码太小、被裁掉一部分或太模糊时也会识别不出来。"
        },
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
        Text(text = "继续扫码", style = MaterialTheme.typography.labelLarge)
    }
    Spacer(modifier = Modifier.height(12.dp))
    FilledTonalButton(
        onClick = { guardTap(state.openedAtUptimeMs, onPickAnotherImage) },
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Text(text = "换一张图片", style = MaterialTheme.typography.labelLarge)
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
    val dismissLabel = if (state.fromHistory) "关闭" else "继续扫码"
    val historyTimestamp = state.historyItem?.takeIf { state.fromHistory }?.let {
        "扫描于 ${TimeFormatters.formatDetailTimestamp(context, it.scannedAtMillis)}"
    }
    val deleteIcon: (@Composable () -> Unit)? = state.historyItem?.takeIf { state.fromHistory }?.let { item ->
        {
            IconButton(onClick = { guardTap(state.openedAtUptimeMs) { onDeleteHistoryItem(item) } }) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = "删除此条历史",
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
                    typeLabel = "通行密钥（FIDO）",
                    title = "来自其他设备的通行密钥请求",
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
                                Text(text = "查看原文")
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
                                Text(text = "收起")
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "图片中有 ${state.multiQrCount} 个二维码，这里显示的是最大的一个。",
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.noAppFound) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "这台设备上没有可验证的 Google Play 服务组件来处理通行密钥请求。",
                        ),
                    )
                } else {
                    if (state.fromHistory && state.historyItem != null) {
                        val rel = TimeFormatters.formatRelativeAge(state.historyItem.scannedAtMillis)
                        NoticeRow(
                            NoticeBanner(
                                NoticeLevel.CAUTION,
                                "这是 $rel 扫的请求。通行密钥二维码有效期很短，点了没反应的话，请在电脑上刷新二维码后重新扫。",
                            ),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "只在你本人正在登录或创建通行密钥时继续。之后的蓝牙与指纹验证由系统完成。",
                        ),
                    )
                }
            }

            is QrContent.WebUrl -> {
                val typeLabel = if (content.isHttpUnencrypted) "网页链接 · 未加密" else "网页链接"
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
                        content.unicodeHost?.let { "显示域名：$it" },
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
                val banners = buildWebUrlBanners(content, state.multiQrCount, state.noAppFound)
                if (banners.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    banners.forEachIndexed { idx, banner ->
                        if (idx > 0) Spacer(modifier = Modifier.height(8.dp))
                        NoticeRow(banner)
                    }
                }
            }

            is QrContent.Otp -> {
                CardHeader(
                    iconRes = R.drawable.ic_encrypted,
                    typeLabel = "二步验证密钥",
                    title = content.displayServiceName,
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = deleteIcon,
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (!content.isMigration) {
                    val (copyFullLabel, triggerCopyFull) = rememberCopyButtonState(
                        defaultLabel = "复制完整链接",
                        openedAtUptimeMs = state.openedAtUptimeMs,
                    ) {
                        onCopyText("OTP 链接", content.rawValue, true)
                    }
                    ContentBox {
                        content.account?.let {
                            KeyValueRow(label = "账号", value = it)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        content.parameterSummary?.let {
                            KeyValueRow(label = "类型", value = it)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        val secret = content.secret.orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "密钥",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(64.dp),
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
                                    contentDescription = if (secretVisible) "隐藏密钥" else "显示密钥",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            TextButton(onClick = triggerCopyFull) {
                                Text(text = copyFullLabel)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "图片中有 ${state.multiQrCount} 个二维码，这里显示的是最大的一个。",
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.noAppFound) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "没有找到验证器应用。可以复制密钥后手动添加。",
                        ),
                    )
                } else {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.CAUTION,
                            "密钥相当于账号的第二把钥匙，不要截图或发给别人。",
                        ),
                    )
                }
            }

            is QrContent.Wifi -> {
                val (copySsidLabel, triggerCopySsid) = rememberCopyButtonState(
                    defaultLabel = "复制名称",
                    openedAtUptimeMs = state.openedAtUptimeMs,
                ) {
                    onCopyText("Wi-Fi 名称", content.ssid, false)
                }
                val wifiTrailing: @Composable () -> Unit = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (copySsidLabel == "已复制") {
                            Text(
                                text = "已复制",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        } else {
                            IconButton(onClick = triggerCopySsid) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_content_copy),
                                    contentDescription = "复制网络名称",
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
                    typeLabel = if (content.isOpen) "Wi-Fi 网络 · 开放" else "Wi-Fi 网络",
                    title = content.ssid,
                    subtitle = historyTimestamp,
                    isDanger = false,
                    trailingAction = wifiTrailing,
                )
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    KeyValueRow(label = "加密", value = content.security.displayLabel)
                    if (!content.isOpen) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val pwd = content.password.orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "密码",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(64.dp),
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
                                    contentDescription = if (secretVisible) "隐藏密码" else "显示密码",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (content.isHidden) {
                        Spacer(modifier = Modifier.height(8.dp))
                        KeyValueRow(label = "隐藏网络", value = "是")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (state.multiQrCount > 1) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "图片中有 ${state.multiQrCount} 个二维码，这里显示的是最大的一个。",
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (content.isOpen) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.CAUTION,
                            "开放网络不加密，注意不要传输敏感内容。",
                        ),
                    )
                } else {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "复制密码后，到 WLAN 设置里选择此网络并粘贴。",
                        ),
                    )
                }
            }

            is QrContent.AppLink -> {
                CardHeader(
                    iconRes = R.drawable.ic_open_in_new,
                    typeLabel = "应用链接",
                    title = content.displayTitle,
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
                            "图片中有 ${state.multiQrCount} 个二维码，这里显示的是最大的一个。",
                        ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (state.noAppFound) {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "没有找到可以打开此链接的应用。可以先复制，装好对应应用后再试。",
                        ),
                    )
                } else {
                    NoticeRow(
                        NoticeBanner(
                            NoticeLevel.INFO,
                            "将交给系统里能处理 ${content.scheme}: 的应用打开。",
                        ),
                    )
                }
            }

            is QrContent.Dangerous -> {
                CardHeader(
                    iconRes = R.drawable.ic_block,
                    typeLabel = "文本 · 已禁用打开",
                    title = "${content.scheme}: 内容",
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
                        "这段内容使用了 ${content.scheme}: 协议。这类链接可能读取本机文件或执行脚本，所以只能查看和复制，不提供打开。",
                    ),
                )
            }

            is QrContent.PlainText -> {
                CardHeader(
                    iconRes = R.drawable.ic_notes,
                    typeLabel = "纯文本 · ${content.rawValue.length} 字",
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
                            "图片中有 ${state.multiQrCount} 个二维码，这里显示的是最大的一个。",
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
            val (copyLabel, triggerCopy) = rememberCopyButtonState("复制内容", openedAt) {
                onCopyText("二维码内容", content.rawValue, false)
            }
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = copyLabel,
                onLeftClick = triggerCopy,
                rightLabel = dismissLabel,
                onRightClick = onDismiss,
            )
        }

        // PlainText: Filled "复制文本" + full-width Outlined dismiss
        content is QrContent.PlainText -> {
            val (copyLabel, triggerCopy) = rememberCopyButtonState("复制文本", openedAt) {
                onCopyText("二维码文本", content.rawValue, false)
            }
            Button(
                onClick = triggerCopy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(text = copyLabel, style = MaterialTheme.typography.labelLarge)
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
            val (copyDefault, copyPayload, sensitive) = when (content) {
                is QrContent.Fido -> Triple("复制原文", content.rawValue, true)
                is QrContent.Otp -> Triple("复制密钥", content.secret ?: content.rawValue, true)
                else -> Triple("复制链接", content.rawValue, false)
            }
            val (copyLabel, triggerCopy) = rememberCopyButtonState(copyDefault, openedAt) {
                onCopyText(copyDefault, copyPayload, sensitive)
            }
            if (hasDangerBanner) {
                SecondaryButtonsRow(
                    stack = stackSecondary,
                    leftLabel = copyLabel,
                    onLeftClick = triggerCopy,
                    rightLabel = dismissLabel,
                    onRightClick = onDismiss,
                )
            } else {
                Button(
                    onClick = triggerCopy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(text = copyLabel, style = MaterialTheme.typography.labelLarge)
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

        // WebUrl with @ userinfo spoofing: demote primary to Tonal "仍要打开", NO Filled button
        content is QrContent.WebUrl && content.hasUserInfo -> {
            val (copyLabel, triggerCopy) = rememberCopyButtonState("复制链接", openedAt) {
                onCopyText("网页链接", content.rawValue, false)
            }
            FilledTonalButton(
                onClick = onPrimaryAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(text = "仍要打开", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.height(12.dp))
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = copyLabel,
                onLeftClick = triggerCopy,
                rightLabel = dismissLabel,
                onRightClick = onDismiss,
            )
        }

        // Wi-Fi secured vs open
        content is QrContent.Wifi -> {
            if (content.isOpen) {
                val (copySsidLabel, triggerCopySsid) = rememberCopyButtonState("复制名称", openedAt) {
                    onCopyText("Wi-Fi 名称", content.ssid, false)
                }
                Button(
                    onClick = onOpenWifiSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(text = "打开 WLAN 设置", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryButtonsRow(
                    stack = stackSecondary,
                    leftLabel = copySsidLabel,
                    onLeftClick = triggerCopySsid,
                    rightLabel = dismissLabel,
                    onRightClick = onDismiss,
                )
            } else {
                val (copyPwdLabel, triggerCopyPwd) = rememberCopyButtonState("复制密码", openedAt) {
                    onCopyText("Wi-Fi 密码", content.password.orEmpty(), true)
                }
                Button(
                    onClick = triggerCopyPwd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                ) {
                    Text(text = copyPwdLabel, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(12.dp))
                SecondaryButtonsRow(
                    stack = stackSecondary,
                    leftLabel = "打开 WLAN 设置",
                    onLeftClick = onOpenWifiSettings,
                    rightLabel = dismissLabel,
                    onRightClick = onDismiss,
                )
            }
        }

        // Standard actionable types: Fido, WebUrl, Otp, AppLink
        else -> {
            val primaryLabel = when (content) {
                is QrContent.Fido -> "打开授权"
                is QrContent.WebUrl -> "打开链接"
                is QrContent.Otp -> if (content.isMigration) "打开验证器" else "添加到验证器"
                is QrContent.AppLink -> when (content.kind) {
                    QrContent.AppLinkKind.TEL -> "打开拨号盘"
                    QrContent.AppLinkKind.MAILTO -> "写邮件"
                    QrContent.AppLinkKind.SMS -> "写短信"
                    QrContent.AppLinkKind.GEO -> "打开地图"
                    QrContent.AppLinkKind.GENERIC -> "用其他应用打开"
                }
                else -> "打开"
            }
            val (copyDefault, copyPayload, sensitive) = when (content) {
                is QrContent.Fido -> Triple("复制原文", content.rawValue, true)
                is QrContent.Otp -> Triple(
                    if (content.isMigration) "复制原文" else "复制密钥",
                    content.secret ?: content.rawValue,
                    true,
                )
                else -> Triple("复制链接", content.rawValue, false)
            }
            val (copyLabel, triggerCopy) = rememberCopyButtonState(copyDefault, openedAt) {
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
                leftLabel = copyLabel,
                onLeftClick = triggerCopy,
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
    val historyTimestamp = "扫描于 ${TimeFormatters.formatDetailTimestamp(context, state.historyItem.scannedAtMillis)}"
    val deleteIcon: @Composable () -> Unit = {
        IconButton(onClick = { guardTap(state.openedAtUptimeMs) { onDeleteHistoryItem(state.historyItem) } }) {
            Icon(
                painter = painterResource(R.drawable.ic_delete),
                contentDescription = "删除此条历史",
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
                typeLabel = "通行密钥（FIDO）",
                title = "来自其他设备的通行密钥请求",
                subtitle = historyTimestamp,
                isDanger = false,
                trailingAction = deleteIcon,
            )
            Spacer(modifier = Modifier.height(16.dp))
            NoticeRow(
                NoticeBanner(
                    NoticeLevel.INFO,
                    "这条请求的原文已清除。通行密钥二维码本来就只在短时间内有效，请在电脑上刷新后重新扫码。",
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(
                onClick = { guardTap(state.openedAtUptimeMs, onDismiss) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = "关闭", style = MaterialTheme.typography.labelLarge)
            }
        }

        is HistoryCardContent.OtpSummary -> {
            CardHeader(
                iconRes = R.drawable.ic_encrypted,
                typeLabel = "二步验证密钥",
                title = summary.serviceName,
                subtitle = historyTimestamp,
                isDanger = false,
                trailingAction = deleteIcon,
            )
            if (!summary.account.isNullOrBlank() || !summary.paramSummary.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                ContentBox {
                    summary.account?.let {
                        KeyValueRow(label = "账号", value = it)
                        if (!summary.paramSummary.isNullOrBlank()) Spacer(modifier = Modifier.height(8.dp))
                    }
                    summary.paramSummary?.let {
                        KeyValueRow(label = "类型", value = it)
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            NoticeRow(
                NoticeBanner(
                    NoticeLevel.INFO,
                    "出于安全考虑，密钥没有保存。需要时请重新扫码。",
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            OutlinedButton(
                onClick = { guardTap(state.openedAtUptimeMs, onDismiss) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(text = "关闭", style = MaterialTheme.typography.labelLarge)
            }
        }

        is HistoryCardContent.WifiSummary -> {
            CardHeader(
                iconRes = R.drawable.ic_wifi,
                typeLabel = if (summary.isOpen) "Wi-Fi 网络 · 开放" else "Wi-Fi 网络",
                title = summary.ssid,
                subtitle = historyTimestamp,
                isDanger = false,
                trailingAction = deleteIcon,
            )
            Spacer(modifier = Modifier.height(16.dp))
            ContentBox {
                KeyValueRow(label = "加密", value = summary.securityLabel)
                if (summary.isHidden) {
                    Spacer(modifier = Modifier.height(8.dp))
                    KeyValueRow(label = "隐藏网络", value = "是")
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            NoticeRow(
                NoticeBanner(
                    NoticeLevel.INFO,
                    if (summary.isOpen) {
                        "可在 WLAN 设置里连接此开放网络。"
                    } else {
                        "出于安全考虑，密码没有保存。需要时请重新扫码。"
                    },
                ),
            )
            Spacer(modifier = Modifier.height(20.dp))
            SecondaryButtonsRow(
                stack = stackSecondary,
                leftLabel = "打开 WLAN 设置",
                onLeftClick = { guardTap(state.openedAtUptimeMs, onOpenWifiSettings) },
                rightLabel = "关闭",
                onRightClick = { guardTap(state.openedAtUptimeMs, onDismiss) },
            )
        }

        is HistoryCardContent.Full -> Unit
    }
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
                Text(text = if (expanded) "收起" else "展开")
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
                Text(text = if (expanded) "收起" else "展开")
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
            modifier = Modifier.width(64.dp),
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
    url: QrContent.WebUrl,
    multiQrCount: Int,
    noAppFound: Boolean,
): List<NoticeBanner> {
    if (noAppFound) {
        return listOf(NoticeBanner(NoticeLevel.INFO, "没有找到浏览器。"))
    }
    val list = mutableListOf<NoticeBanner>()
    if (url.hasUserInfo) {
        list += NoticeBanner(
            NoticeLevel.DANGER,
            "链接里有「@」伪装：实际打开的网站是 ${url.asciiHost}，「@」前面的内容不是网址。",
        )
    }
    if (url.isIdn) {
        list += NoticeBanner(
            NoticeLevel.CAUTION,
            "域名包含非英文字符，可能与常见网站形近，请按上方实际域名核对。",
        )
    }
    if (url.isHttpUnencrypted) {
        list += NoticeBanner(
            NoticeLevel.CAUTION,
            "未加密连接（HTTP），内容可能被窃看或篡改。",
        )
    }
    if (url.isIpHost) {
        list += NoticeBanner(
            NoticeLevel.CAUTION,
            "直接使用 IP 地址，无法通过域名判断归属。",
        )
    }
    val prioritized = list.take(2).toMutableList()
    if (multiQrCount > 1 && prioritized.size < 2) {
        prioritized += NoticeBanner(
            NoticeLevel.INFO,
            "图片中有 $multiQrCount 个二维码，这里显示的是最大的一个。",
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
