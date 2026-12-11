package site.code4j.liteqr.ui.scanner

import android.os.SystemClock
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import site.code4j.liteqr.R
import site.code4j.liteqr.scan.CameraQrAnalyzer
import site.code4j.liteqr.scan.QrDecoder
import site.code4j.liteqr.ui.components.ThreeCornerMark
import site.code4j.liteqr.ui.theme.ViewfinderTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CameraPermissionUiState {
    Granted,
    FirstRequesting,
    DeniedOnce,
    PermanentlyDenied,
}

private data class FocusIndicatorState(
    val id: Long,
    val position: Offset,
    val succeeded: Boolean? = null,
)

@Composable
fun ScannerScreen(
    permissionState: CameraPermissionUiState,
    launchedFromShareWithoutPermission: Boolean,
    isCardOpen: Boolean,
    isScanLocked: Boolean,
    shouldPauseAnalysis: () -> Boolean,
    qrDecoder: QrDecoder,
    onFrameResult: (primaryText: String?, visibleTexts: Set<String>) -> Unit,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickFromGallery: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var camera by remember { mutableStateOf<Camera?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var hasFlash by remember { mutableStateOf(true) }
    var torchEnabled by remember { mutableStateOf(false) }
    var currentZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var lastPinchUptimeMs by remember { mutableLongStateOf(0L) }
    var zoomAnimJob by remember { mutableStateOf<Job?>(null) }
    var cameraError by remember { mutableStateOf(false) }
    var cameraRetryKey by remember { mutableIntStateOf(0) }
    var previewReady by remember { mutableStateOf(false) }
    var focusIndicator by remember { mutableStateOf<FocusIndicatorState?>(null) }
    var hintText by remember { mutableStateOf<String?>(null) }
    var hasPlayedHintsThisEntry by remember { mutableStateOf(false) }

    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember(qrDecoder) {
        CameraQrAnalyzer(
            decoder = qrDecoder,
            onFrameResult = { primary, visible ->
                if (!shouldPauseAnalysis()) {
                    onFrameResult(primary, visible)
                }
            },
        )
    }

    LaunchedEffect(isCardOpen, isScanLocked) {
        analyzer.setPaused(isCardOpen || isScanLocked)
    }

    // Properly observe and detach previewStreamState so old PreviewViews never leak across History transitions
    DisposableEffect(previewView) {
        val pv = previewView
        if (pv == null) {
            onDispose {}
        } else {
            val observer = Observer<PreviewView.StreamState> { streamState ->
                previewReady = streamState == PreviewView.StreamState.STREAMING
            }
            pv.previewStreamState.observeForever(observer)
            onDispose {
                pv.previewStreamState.removeObserver(observer)
                previewReady = false
            }
        }
    }

    // Observe CameraX cameraState errors (occupied by another app, policy disabled, fatal error)
    DisposableEffect(camera) {
        val cam = camera
        if (cam == null) {
            onDispose {}
        } else {
            val observer = Observer<CameraState> { state ->
                val code = state.error?.code
                if (code == CameraState.ERROR_CAMERA_IN_USE ||
                    code == CameraState.ERROR_MAX_CAMERAS_IN_USE ||
                    code == CameraState.ERROR_CAMERA_DISABLED ||
                    code == CameraState.ERROR_CAMERA_FATAL_ERROR
                ) {
                    cameraError = true
                }
            }
            cam.cameraInfo.cameraState.observeForever(observer)
            onDispose {
                cam.cameraInfo.cameraState.removeObserver(observer)
            }
        }
    }

    // Reset torch and zoom when leaving foreground (UI spec §4.5, §4.6)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                camera?.cameraControl?.enableTorch(false)
                torchEnabled = false
                camera?.cameraControl?.setZoomRatio(1f)
                currentZoom = 1f
                lastPinchUptimeMs = 0L
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            analyzer.setPaused(true)
            camera?.cameraControl?.enableTorch(false)
            analyzerExecutor.shutdown()
        }
    }

    // Play entry hint at most once per entry (UI spec §4.3)
    LaunchedEffect(permissionState, cameraError) {
        if (permissionState != CameraPermissionUiState.Granted || cameraError) {
            hintText = null
            return@LaunchedEffect
        }
        if (hasPlayedHintsThisEntry) return@LaunchedEffect
        hasPlayedHintsThisEntry = true

        hintText = context.getString(R.string.scanner_hint_align)
        delay(3000L)
        hintText = null

        delay(5000L)
        if (!isCardOpen && !isScanLocked) {
            hintText = context.getString(R.string.scanner_hint_zoom)
            delay(5000L)
            hintText = null
        }
    }

    // Collapse expanded zoom pill 1.2s after last pinch update (works reliably even without lift callback)
    LaunchedEffect(lastPinchUptimeMs) {
        if (lastPinchUptimeMs > 0L) {
            delay(1200L)
            lastPinchUptimeMs = 0L
        }
    }

    val previewAlpha by animateFloatAsState(
        targetValue = if (previewReady) 1f else 0f,
        animationSpec = tween(durationMillis = 150),
        label = "previewAlpha",
    )

    val canUseCamera = permissionState == CameraPermissionUiState.Granted && !cameraError

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ViewfinderTokens.Background),
    ) {
        val screenWidthDp = maxWidth
        val screenHeightDp = maxHeight
        val guideSize = minOf(screenWidthDp * 0.68f, 280.dp)

        // 1. Full-bleed CameraX PreviewView
        if (canUseCamera) {
            AndroidView(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(previewAlpha)
                    .pointerInput(camera, maxZoom) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            val cam = camera ?: return@detectTransformGestures
                            if (maxZoom <= 1.05f) return@detectTransformGestures
                            if (abs(zoomChange - 1f) > 0.005f) {
                                zoomAnimJob?.cancel()
                                val nextZoom = (currentZoom * zoomChange).coerceIn(1f, minOf(maxZoom, 8f))
                                currentZoom = nextZoom
                                cam.cameraControl.setZoomRatio(nextZoom)
                                lastPinchUptimeMs = SystemClock.uptimeMillis()
                            }
                        }
                    }
                    .pointerInput(camera, previewView) {
                        detectTapGestures { tapOffset ->
                            hintText = null
                            val cam = camera ?: return@detectTapGestures
                            val pv = previewView ?: return@detectTapGestures
                            val point = pv.meteringPointFactory.createPoint(tapOffset.x, tapOffset.y)
                            val action = FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                            )
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()

                            val focusId = System.nanoTime()
                            focusIndicator = FocusIndicatorState(id = focusId, position = tapOffset, succeeded = null)
                            val future = cam.cameraControl.startFocusAndMetering(action)
                            future.addListener(
                                {
                                    val ok = runCatching { future.get().isFocusSuccessful }.getOrDefault(false)
                                    if (focusIndicator?.id == focusId) {
                                        focusIndicator = FocusIndicatorState(
                                            id = focusId,
                                            position = tapOffset,
                                            succeeded = ok,
                                        )
                                    }
                                },
                                ContextCompat.getMainExecutor(context),
                            )
                        }
                    },
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                        previewView = this
                    }
                },
            )

            // Bind CameraX lifecycle safely with disposed guard to prevent late binding after leaving screen
            DisposableEffect(lifecycleOwner, previewView, cameraRetryKey) {
                val pv = previewView
                if (pv == null) {
                    onDispose {}
                } else {
                    var disposed = false
                    var boundProvider: ProcessCameraProvider? = null
                    var boundAnalysis: ImageAnalysis? = null
                    val providerFuture = ProcessCameraProvider.getInstance(context)
                    val mainExecutor = ContextCompat.getMainExecutor(context)

                    providerFuture.addListener(
                        {
                            if (disposed) return@addListener
                            runCatching {
                                val provider = providerFuture.get()
                                if (disposed) return@addListener
                                boundProvider = provider

                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = pv.surfaceProvider
                                }

                                val resolutionSelector = ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            android.util.Size(1280, 720),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                        ),
                                    )
                                    .build()

                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setResolutionSelector(resolutionSelector)
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also {
                                        it.setAnalyzer(analyzerExecutor, analyzer)
                                    }
                                boundAnalysis = imageAnalysis

                                provider.unbindAll()
                                val boundCamera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    imageAnalysis,
                                )
                                camera = boundCamera
                                cameraError = false
                                hasFlash = boundCamera.cameraInfo.hasFlashUnit()
                                val zoomState = boundCamera.cameraInfo.zoomState.value
                                maxZoom = (zoomState?.maxZoomRatio ?: 1f).coerceAtLeast(1f)
                                currentZoom = 1f
                                boundCamera.cameraControl.setZoomRatio(1f)
                                boundCamera.cameraControl.enableTorch(false)
                                torchEnabled = false
                            }.onFailure {
                                if (!disposed) {
                                    cameraError = true
                                }
                            }
                        },
                        mainExecutor,
                    )

                    onDispose {
                        disposed = true
                        runCatching {
                            boundAnalysis?.clearAnalyzer()
                            camera?.cameraControl?.enableTorch(false)
                            boundProvider?.unbindAll()
                        }
                        camera = null
                    }
                }
            }
        }

        // 2. Top status-bar scrim gradient (96dp, 40% black -> transparent)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0x66000000), Color.Transparent),
                    ),
                ),
        )

        // 3. Central visual layer: viewfinder guide OR permission/error guidance
        when {
            canUseCamera -> {
                ViewfinderGuideLayer(
                    guideSize = guideSize,
                    centerYOffset = screenHeightDp * 0.42f - guideSize / 2,
                    isScanLocked = isScanLocked,
                    hintText = if (isCardOpen) null else hintText,
                )
            }
            launchedFromShareWithoutPermission || permissionState == CameraPermissionUiState.FirstRequesting -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = screenHeightDp * 0.42f - guideSize / 2),
                    contentAlignment = Alignment.Center,
                ) {
                    ThreeCornerMark(
                        modifier = Modifier.size(guideSize),
                        bracketColor = ViewfinderTokens.ContentDisabled,
                        dotColor = ViewfinderTokens.ContentDisabled,
                    )
                }
            }
            cameraError -> {
                CenterStatusGuidance(
                    iconRes = R.drawable.ic_no_photography,
                    title = stringResource(R.string.scanner_camera_unavailable_title),
                    description = stringResource(R.string.scanner_camera_unavailable_desc),
                    primaryButtonLabel = stringResource(R.string.scanner_action_retry),
                    onPrimaryClick = {
                        cameraError = false
                        cameraRetryKey++
                    },
                    secondaryLabel = stringResource(R.string.scanner_action_pick_gallery),
                    onSecondaryClick = onPickFromGallery,
                )
            }
            permissionState == CameraPermissionUiState.DeniedOnce -> {
                CenterStatusGuidance(
                    iconRes = R.drawable.ic_no_photography,
                    title = stringResource(R.string.scanner_permission_needed_title),
                    description = stringResource(R.string.scanner_permission_needed_desc),
                    primaryButtonLabel = stringResource(R.string.scanner_action_allow_camera),
                    onPrimaryClick = onRequestPermission,
                    secondaryLabel = stringResource(R.string.scanner_action_pick_gallery),
                    onSecondaryClick = onPickFromGallery,
                )
            }
            permissionState == CameraPermissionUiState.PermanentlyDenied -> {
                CenterStatusGuidance(
                    iconRes = R.drawable.ic_no_photography,
                    title = stringResource(R.string.scanner_permission_denied_title),
                    description = stringResource(R.string.scanner_permission_denied_desc),
                    primaryButtonLabel = stringResource(R.string.scanner_action_open_settings),
                    onPrimaryClick = onOpenSettings,
                    secondaryLabel = stringResource(R.string.scanner_action_pick_gallery),
                    onSecondaryClick = onPickFromGallery,
                )
            }
        }

        // 4. Tap-to-focus ring overlay
        focusIndicator?.let { indicator ->
            TapFocusRing(
                indicator = indicator,
                onFinished = {
                    if (focusIndicator?.id == indicator.id) {
                        focusIndicator = null
                    }
                },
            )
        }

        // 5. Bottom floating controls: Zoom pill + Tool capsule (Gallery · Flashlight · History)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (canUseCamera && maxZoom > 1.05f) {
                val zoomExpanded = lastPinchUptimeMs > 0L
                val zoomActive = currentZoom > 1.05f
                ZoomPill(
                    zoomRatio = currentZoom,
                    expanded = zoomExpanded,
                    active = zoomActive,
                    onClick = {
                        val cam = camera ?: return@ZoomPill
                        val target = if (currentZoom <= 1.05f) minOf(2f, maxZoom) else 1f
                        zoomAnimJob?.cancel()
                        zoomAnimJob = scope.launch {
                            val anim = Animatable(currentZoom)
                            anim.animateTo(
                                targetValue = target,
                                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                            ) {
                                currentZoom = value
                                cam.cameraControl.setZoomRatio(value)
                            }
                        }
                    },
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            BottomToolCapsule(
                showFlashlight = hasFlash,
                flashlightEnabled = canUseCamera && hasFlash,
                torchOn = torchEnabled,
                onPickFromGallery = onPickFromGallery,
                onToggleTorch = {
                    val cam = camera ?: return@BottomToolCapsule
                    if (!hasFlash) return@BottomToolCapsule
                    val next = !torchEnabled
                    torchEnabled = next
                    cam.cameraControl.enableTorch(next)
                },
                onOpenHistory = onOpenHistory,
            )
        }
    }
}

@Composable
private fun ViewfinderGuideLayer(
    guideSize: androidx.compose.ui.unit.Dp,
    centerYOffset: androidx.compose.ui.unit.Dp,
    isScanLocked: Boolean,
    hintText: String?,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "guideBreathing")
    val breathScale by infiniteTransition.animateFloat(
        initialValue = 1.000f,
        targetValue = 1.025f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathScale",
    )
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 0.64f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathAlpha",
    )

    val emphasizedDecel = remember { CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f) }
    val lockScale by animateFloatAsState(
        targetValue = if (isScanLocked) 0.94f else 1f,
        animationSpec = tween(durationMillis = if (isScanLocked) 220 else 300, easing = emphasizedDecel),
        label = "lockScale",
    )
    val strokeWidth by animateDpAsState(
        targetValue = if (isScanLocked) 4.dp else 3.dp,
        animationSpec = tween(durationMillis = 220, easing = emphasizedDecel),
        label = "lockStroke",
    )
    val bracketColor by animateColorAsState(
        targetValue = if (isScanLocked) ViewfinderTokens.Signal else Color.White,
        animationSpec = tween(durationMillis = 220),
        label = "bracketColor",
    )

    val pulseProgress = remember { Animatable(0f) }
    LaunchedEffect(isScanLocked) {
        if (isScanLocked) {
            pulseProgress.snapTo(0f)
            delay(220L)
            pulseProgress.animateTo(1f, animationSpec = tween(durationMillis = 300))
        } else {
            pulseProgress.snapTo(0f)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .offset(y = centerYOffset.coerceAtLeast(32.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ThreeCornerMark(
            modifier = Modifier
                .size(guideSize)
                .graphicsLayer {
                    // Apply animated alpha and combined scale in draw phase to avoid per-frame recomposition
                    val s = lockScale * (if (isScanLocked) 1f else breathScale)
                    scaleX = s
                    scaleY = s
                    alpha = if (isScanLocked) 1f else breathAlpha
                },
            bracketColor = bracketColor,
            dotColor = ViewfinderTokens.Signal,
            strokeWidth = strokeWidth,
            pulseProgress = pulseProgress.value,
        )

        Spacer(modifier = Modifier.height(20.dp))

        AnimatedVisibility(
            visible = !hintText.isNullOrBlank() && !isScanLocked,
            enter = fadeIn(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(200)),
        ) {
            Text(
                text = hintText.orEmpty(),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = ViewfinderTokens.Content,
                    shadow = Shadow(
                        color = Color(0xCC000000),
                        offset = Offset(0f, 1f),
                        blurRadius = 8f,
                    ),
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

@Composable
private fun TapFocusRing(
    indicator: FocusIndicatorState,
    onFinished: () -> Unit,
) {
    val scale = remember(indicator.id) { Animatable(1.4f) }
    val alpha = remember(indicator.id) { Animatable(1f) }
    val ringColor = if (indicator.succeeded == true) ViewfinderTokens.Signal else Color.White

    LaunchedEffect(indicator.id) {
        scale.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 250, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)),
        )
        delay(650L)
        alpha.animateTo(0f, animationSpec = tween(durationMillis = 200))
        onFinished()
    }

    val ringSizeDp = 64.dp
    val halfPx = with(LocalDensity.current) { (ringSizeDp / 2).toPx() }

    Canvas(
        modifier = Modifier
            .offset {
                IntOffset(
                    x = (indicator.position.x - halfPx).roundToInt(),
                    y = (indicator.position.y - halfPx).roundToInt(),
                )
            }
            .size(ringSizeDp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
            },
    ) {
        drawCircle(
            color = ringColor,
            radius = size.minDimension / 2f,
            style = Stroke(width = 1.5.dp.toPx()),
        )
    }
}

@Composable
private fun ZoomPill(
    zoomRatio: Float,
    expanded: Boolean,
    active: Boolean,
    onClick: () -> Unit,
) {
    val pillHeight by animateDpAsState(
        targetValue = if (expanded) 44.dp else 36.dp,
        animationSpec = tween(durationMillis = if (expanded) 150 else 200),
        label = "zoomHeight",
    )
    val bgColor by animateColorAsState(
        targetValue = if (active) ViewfinderTokens.ActiveContainer else ViewfinderTokens.ControlScrim,
        animationSpec = tween(durationMillis = 150),
        label = "zoomBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (active) ViewfinderTokens.OnActive else ViewfinderTokens.Content,
        animationSpec = tween(durationMillis = 150),
        label = "zoomFg",
    )
    val roundedTenth = (zoomRatio * 10f).roundToInt() / 10f
    val formatted = if (abs(roundedTenth - roundedTenth.roundToInt()) < 0.05f) {
        "${roundedTenth.roundToInt()}×"
    } else {
        String.format(Locale.US, "%.1f×", roundedTenth)
    }

    val zoomCd = stringResource(R.string.scanner_cd_zoom, formatted)

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 52.dp, minHeight = 48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = zoomCd
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 52.dp)
                .height(pillHeight)
                .clip(RoundedCornerShape(50))
                .background(bgColor)
                .border(1.dp, ViewfinderTokens.Hairline, RoundedCornerShape(50))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = formatted,
                style = MaterialTheme.typography.labelLarge.copy(
                    color = fgColor,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun BottomToolCapsule(
    showFlashlight: Boolean,
    flashlightEnabled: Boolean,
    torchOn: Boolean,
    onPickFromGallery: () -> Unit,
    onToggleTorch: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val capsuleWidth = if (showFlashlight) 184.dp else 124.dp
    val torchCircleColor by animateColorAsState(
        targetValue = if (torchOn && flashlightEnabled) ViewfinderTokens.ActiveContainer else Color.Transparent,
        animationSpec = tween(durationMillis = 150),
        label = "torchCircle",
    )
    val torchIconColor by animateColorAsState(
        targetValue = when {
            !flashlightEnabled -> ViewfinderTokens.ContentDisabled
            torchOn -> ViewfinderTokens.OnActive
            else -> ViewfinderTokens.Content
        },
        animationSpec = tween(durationMillis = 150),
        label = "torchIcon",
    )

    Row(
        modifier = Modifier
            .width(capsuleWidth)
            .height(64.dp)
            .clip(RoundedCornerShape(50))
            .background(ViewfinderTokens.ControlScrim)
            .border(1.dp, ViewfinderTokens.Hairline, RoundedCornerShape(50))
            // Consume taps on the 4dp button gaps so they do not bleed into camera tap-to-focus
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CapsuleIconButton(
            iconRes = R.drawable.ic_photo_library,
            contentDescription = stringResource(R.string.scanner_cd_pick_gallery),
            tint = ViewfinderTokens.Content,
            enabled = true,
            onClick = onPickFromGallery,
        )

        if (showFlashlight) {
            val torchCd = stringResource(
                if (torchOn) R.string.scanner_cd_torch_off else R.string.scanner_cd_torch_on,
            )
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(64.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = flashlightEnabled,
                        role = Role.Switch,
                        onClick = onToggleTorch,
                    )
                    .semantics {
                        contentDescription = torchCd
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(torchCircleColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(
                            if (torchOn && flashlightEnabled) R.drawable.ic_flashlight_on else R.drawable.ic_flashlight_off,
                        ),
                        contentDescription = null,
                        tint = torchIconColor,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        CapsuleIconButton(
            iconRes = R.drawable.ic_history,
            contentDescription = stringResource(R.string.scanner_cd_history),
            tint = ViewfinderTokens.Content,
            enabled = true,
            onClick = onOpenHistory,
        )
    }
}

@Composable
private fun CapsuleIconButton(
    iconRes: Int,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(56.dp)
            .height(64.dp)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun CenterStatusGuidance(
    iconRes: Int,
    title: String,
    description: String,
    primaryButtonLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String,
    onSecondaryClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = 100.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 280.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = ViewfinderTokens.ContentDim,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = ViewfinderTokens.ContentDim,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onPrimaryClick,
                modifier = Modifier.height(48.dp),
            ) {
                Text(text = primaryButtonLabel)
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onSecondaryClick,
                modifier = Modifier.height(48.dp),
            ) {
                Text(
                    text = secondaryLabel,
                    color = ViewfinderTokens.Signal,
                )
            }
        }
    }
}
