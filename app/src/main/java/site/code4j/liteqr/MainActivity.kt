package site.code4j.liteqr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import site.code4j.liteqr.entry.ScannerTileService
import site.code4j.liteqr.entry.ShareIntentExtractor
import site.code4j.liteqr.launch.ActionDispatcher
import site.code4j.liteqr.launch.DispatchResult
import site.code4j.liteqr.ui.history.HistoryScreen
import site.code4j.liteqr.ui.scanner.ScannerScreen
import site.code4j.liteqr.ui.sheet.ResultBottomSheet
import site.code4j.liteqr.ui.state.AppScreen
import site.code4j.liteqr.ui.state.ScannerViewModel
import site.code4j.liteqr.ui.theme.LiteQrAdaptiveTheme
import site.code4j.liteqr.ui.theme.LiteQrViewfinderTheme
import site.code4j.liteqr.util.HapticsHelper

class MainActivity : ComponentActivity() {

    private val viewModel: ScannerViewModel by viewModels()

    private val requestCameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onPermissionRequestResult(
            granted = granted,
            shouldShowRationale = shouldShowRequestPermissionRationale(Manifest.permission.CAMERA),
        )
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.decodeImageUri(
                contentResolver = contentResolver,
                uri = uri,
                fromShare = false,
                hasCameraPermission = hasCameraPermission(),
                onQrFound = { HapticsHelper.vibrateScanSuccess(this) },
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        applySystemBars(lightIconsOnDark = true)
        if (hasCameraPermission()) {
            viewModel.onPermissionCheckGranted()
        }

        val handledShare = handleIncomingIntent(intent)
        val hasActiveShareCard = viewModel.uiState.value.launchedFromShareWithoutPermission ||
            viewModel.uiState.value.sheetState != null
        if (!handledShare && !hasActiveShareCard && !hasCameraPermission() && !viewModel.hasAskedCameraPermission) {
            requestCameraPermission()
        }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()

            // Keep light status bar icons on dark viewfinder, adaptive icons on history
            LaunchedEffect(uiState.screen, systemDark) {
                val useDarkBar = uiState.screen == AppScreen.Scanner || systemDark
                applySystemBars(lightIconsOnDark = useDarkBar)
            }

            // If launched via Share without camera permission, wait until result card closes before prompting
            LaunchedEffect(uiState.sheetState, uiState.screen, uiState.isDecodingImage) {
                if (uiState.screen == AppScreen.Scanner &&
                    uiState.sheetState == null &&
                    !uiState.isDecodingImage &&
                    !uiState.launchedFromShareWithoutPermission &&
                    !hasCameraPermission() &&
                    !viewModel.hasAskedCameraPermission
                ) {
                    requestCameraPermission()
                }
            }

            BackHandler(enabled = uiState.screen == AppScreen.History && uiState.sheetState == null) {
                viewModel.closeHistory()
            }

            val enterEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
            val exitEasing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

            AnimatedContent(
                targetState = uiState.screen,
                transitionSpec = {
                    if (targetState == AppScreen.History) {
                        (slideInVertically(
                            animationSpec = tween(300, easing = enterEasing),
                            initialOffsetY = { it / 10 },
                        ) + fadeIn(tween(300, easing = enterEasing))) togetherWith
                            fadeOut(tween(200))
                    } else {
                        fadeIn(tween(200)) togetherWith
                            (slideOutVertically(
                                animationSpec = tween(200, easing = exitEasing),
                                targetOffsetY = { it / 10 },
                            ) + fadeOut(tween(200, easing = exitEasing)))
                    }
                },
                label = "screenTransition",
            ) { screen ->
                when (screen) {
                    AppScreen.Scanner -> {
                        LiteQrViewfinderTheme {
                            ScannerScreen(
                                permissionState = uiState.permissionUiState,
                                launchedFromShareWithoutPermission = uiState.launchedFromShareWithoutPermission,
                                isCardOpen = uiState.sheetState != null || uiState.isDecodingImage,
                                isScanLocked = uiState.isScanLocked,
                                shouldPauseAnalysis = viewModel::shouldPauseCameraAnalysis,
                                qrDecoder = viewModel.qrDecoder,
                                onFrameResult = { primary, visible ->
                                    viewModel.onCameraFrameEvaluated(
                                        primaryText = primary,
                                        allVisibleTexts = visible,
                                        onScanAccepted = { HapticsHelper.vibrateScanSuccess(this@MainActivity) },
                                    )
                                },
                                onRequestPermission = ::requestCameraPermission,
                                onOpenSettings = { ActionDispatcher.openAppDetailsSettings(this@MainActivity) },
                                onPickFromGallery = ::launchGalleryPicker,
                                onOpenHistory = { viewModel.openHistory() },
                            )
                        }
                    }

                    AppScreen.History -> {
                        LiteQrAdaptiveTheme {
                            HistoryScreen(
                                items = uiState.historyItems,
                                showClearDialog = uiState.showClearHistoryDialog,
                                undoEventId = uiState.undoEventId,
                                hasPendingUndo = uiState.hasPendingUndo,
                                onBack = { viewModel.closeHistory() },
                                onItemClick = { viewModel.openHistoryItem(it) },
                                onDeleteItem = { viewModel.deleteHistoryItem(it, closeCardIfOpen = false) },
                                onUndoDelete = { viewModel.undoLastDelete() },
                                onUndoDismissed = { viewModel.clearUndoBuffer() },
                                onRequestClearAll = { viewModel.requestClearHistoryConfirmation() },
                                onDismissClearAll = { viewModel.dismissClearHistoryConfirmation() },
                                onConfirmClearAll = { viewModel.confirmClearAllHistory() },
                            )
                        }
                    }
                }
            }

            // Shared result confirmation card at Activity root (follows system light/dark theme)
            uiState.sheetState?.let { activeSheet ->
                LiteQrAdaptiveTheme {
                    ResultBottomSheet(
                        sheetState = activeSheet,
                        isOverDarkViewfinder = uiState.screen == AppScreen.Scanner,
                        onDismiss = { viewModel.dismissSheet() },
                        onPrimaryAction = { content ->
                            when (ActionDispatcher.dispatchPrimary(this@MainActivity, content)) {
                                DispatchResult.Launched -> viewModel.dismissSheet()
                                DispatchResult.NoAppFound -> viewModel.markNoAppFound()
                            }
                        },
                        onOpenWifiSettings = {
                            ActionDispatcher.openWifiSettings(this@MainActivity)
                            viewModel.dismissSheet()
                        },
                        onCopyText = { label, text, sensitive ->
                            ActionDispatcher.copyToClipboard(
                                context = this@MainActivity,
                                label = label,
                                text = text,
                                isSensitive = sensitive,
                            )
                        },
                        onDeleteHistoryItem = { item ->
                            viewModel.deleteHistoryItem(item, closeCardIfOpen = true)
                        },
                        onPickAnotherImage = {
                            viewModel.dismissSheet()
                            launchGalleryPicker()
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Only recover to Granted when returning from system settings; never overwrite FirstRequesting / DeniedOnce
        if (hasCameraPermission()) {
            viewModel.onPermissionCheckGranted()
        }
        if (viewModel.uiState.value.screen == AppScreen.History) {
            viewModel.refreshHistory()
        }
    }

    private fun handleIncomingIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        if (intent.action == ScannerTileService.ACTION_LAUNCH_FROM_TILE) {
            viewModel.closeHistory()
            return false
        }
        val sharedUri = ShareIntentExtractor.extractNewSharedImageUri(intent, packageName)
        if (sharedUri != null) {
            viewModel.decodeImageUri(
                contentResolver = contentResolver,
                uri = sharedUri,
                fromShare = true,
                hasCameraPermission = hasCameraPermission(),
                onQrFound = { HapticsHelper.vibrateScanSuccess(this) },
            )
            return true
        }
        return false
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestCameraPermission() {
        viewModel.onPermissionRequestDispatched()
        requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun launchGalleryPicker() {
        runCatching {
            pickImageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }
    }

    private fun applySystemBars(lightIconsOnDark: Boolean) {
        if (lightIconsOnDark) {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            )
        } else {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            )
        }
    }
}
