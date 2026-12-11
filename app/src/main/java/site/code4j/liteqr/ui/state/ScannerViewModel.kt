package site.code4j.liteqr.ui.state

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import site.code4j.liteqr.LiteQrApplication
import site.code4j.liteqr.content.QrContent
import site.code4j.liteqr.content.QrContentParser
import site.code4j.liteqr.history.HistoryCardContent
import site.code4j.liteqr.history.HistoryItem
import site.code4j.liteqr.history.HistoryRepository
import site.code4j.liteqr.scan.ImageDecodeResult
import site.code4j.liteqr.scan.ImageFileDecoder
import site.code4j.liteqr.scan.ZxingCppQrDecoder
import site.code4j.liteqr.ui.scanner.CameraPermissionUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppScreen {
    Scanner,
    History,
}

sealed interface ResultSheetState {
    data object DecodingImage : ResultSheetState

    data class Scanned(
        val content: QrContent,
        val multiQrCount: Int = 1,
        val fromHistory: Boolean = false,
        val historyItem: HistoryItem? = null,
        val noAppFound: Boolean = false,
        val openedAtUptimeMs: Long = SystemClock.uptimeMillis(),
    ) : ResultSheetState

    data class HistorySummary(
        val summary: HistoryCardContent,
        val historyItem: HistoryItem,
        val openedAtUptimeMs: Long = SystemClock.uptimeMillis(),
    ) : ResultSheetState

    data class ImageError(
        val unreadable: Boolean,
        val openedAtUptimeMs: Long = SystemClock.uptimeMillis(),
    ) : ResultSheetState
}

data class MainUiState(
    val screen: AppScreen = AppScreen.Scanner,
    val sheetState: ResultSheetState? = null,
    val isScanLocked: Boolean = false,
    val isDecodingImage: Boolean = false,
    val permissionUiState: CameraPermissionUiState = CameraPermissionUiState.FirstRequesting,
    val historyItems: List<HistoryItem> = emptyList(),
    val showClearHistoryDialog: Boolean = false,
    val undoEventId: Long = 0L,
    val hasPendingUndo: Boolean = false,
    val launchedFromShareWithoutPermission: Boolean = false,
)

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val historyRepository: HistoryRepository =
        (application as LiteQrApplication).historyRepository

    val qrDecoder = ZxingCppQrDecoder()
    private val imageFileDecoder = ImageFileDecoder(qrDecoder)

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // Synchronized across CameraX analyzer thread and Main thread
    private val scanGuardLock = Any()
    private var suppressedRawText: String? = null
    private var suppressedLastSeenUptimeMs: Long = 0L
    private var lastFrameEvaluatedUptimeMs: Long = 0L
    private var resumeScanningAfterUptimeMs: Long = 0L

    // Survives Activity config changes (e.g. theme/font scale switches)
    var hasAskedCameraPermission: Boolean = false
        private set
    private var permissionRequestStartedAtMs: Long = 0L

    private var imageDecodeJob: Job? = null
    private var imageDecodeGeneration: Long = 0L
    private var lastDeletedItem: HistoryItem? = null
    private var historyLoadedOnce = false

    fun onPermissionCheckGranted() {
        _uiState.update { it.copy(permissionUiState = CameraPermissionUiState.Granted) }
    }

    fun onPermissionRequestDispatched() {
        hasAskedCameraPermission = true
        permissionRequestStartedAtMs = SystemClock.uptimeMillis()
    }

    fun onPermissionRequestResult(granted: Boolean, shouldShowRationale: Boolean) {
        hasAskedCameraPermission = true
        val elapsedMs = SystemClock.uptimeMillis() - permissionRequestStartedAtMs
        val nextState = when {
            granted -> CameraPermissionUiState.Granted
            shouldShowRationale -> CameraPermissionUiState.DeniedOnce
            // Only mark permanently denied if Android returned immediately without displaying a prompt
            elapsedMs < 350L -> CameraPermissionUiState.PermanentlyDenied
            else -> CameraPermissionUiState.DeniedOnce
        }
        _uiState.update { it.copy(permissionUiState = nextState) }
    }

    fun shouldPauseCameraAnalysis(): Boolean {
        val state = _uiState.value
        if (state.screen != AppScreen.Scanner) return true
        if (state.sheetState != null || state.isScanLocked || state.isDecodingImage) return true
        val resumeAfter = synchronized(scanGuardLock) { resumeScanningAfterUptimeMs }
        return SystemClock.uptimeMillis() < resumeAfter
    }

    /**
     * Called from CameraX analyzer worker thread.
     * Enforces gap-aware 1s absence suppression and atomic single-transition acceptance.
     */
    fun onCameraFrameEvaluated(
        primaryText: String?,
        allVisibleTexts: Set<String>,
        onScanAccepted: () -> Unit,
    ) {
        val acceptedText: String = synchronized(scanGuardLock) {
            val now = SystemClock.uptimeMillis()
            val state = _uiState.value
            if (state.screen != AppScreen.Scanner ||
                state.sheetState != null ||
                state.isScanLocked ||
                state.isDecodingImage ||
                now < resumeScanningAfterUptimeMs
            ) {
                return
            }

            // If frame stream paused (returned from another app/history), do not let wall-clock gap
            // prematurely clear suppression on the very first blurry frame.
            if (lastFrameEvaluatedUptimeMs > 0L && now - lastFrameEvaluatedUptimeMs > FRAME_GAP_RESET_MS) {
                if (suppressedRawText != null) {
                    suppressedLastSeenUptimeMs = now
                }
            }
            lastFrameEvaluatedUptimeMs = now

            val suppressed = suppressedRawText
            if (suppressed != null) {
                if (suppressed in allVisibleTexts) {
                    suppressedLastSeenUptimeMs = now
                    if (primaryText == null || primaryText == suppressed) {
                        return
                    }
                } else if (now - suppressedLastSeenUptimeMs >= SAME_CODE_ABSENCE_MS) {
                    suppressedRawText = null
                }
            }

            val candidate = primaryText?.takeIf { it.isNotBlank() } ?: return
            if (candidate == suppressedRawText) return

            suppressedRawText = candidate
            suppressedLastSeenUptimeMs = now
            var locked = false
            _uiState.update { current ->
                if (current.screen != AppScreen.Scanner ||
                    current.sheetState != null ||
                    current.isScanLocked ||
                    current.isDecodingImage
                ) {
                    current
                } else {
                    locked = true
                    current.copy(isScanLocked = true)
                }
            }
            if (!locked) return
            candidate
        }

        val parsed = QrContentParser.parse(acceptedText)
        onScanAccepted()

        viewModelScope.launch {
            // Brief 120ms lock highlight before sheet enters (UI spec §4.3)
            delay(120L)
            if (_uiState.value.screen != AppScreen.Scanner || !_uiState.value.isScanLocked) {
                return@launch
            }
            val savedItem = runCatching { historyRepository.record(parsed) }.getOrNull()
            _uiState.update { current ->
                if (current.screen != AppScreen.Scanner || !current.isScanLocked) {
                    current
                } else {
                    current.copy(
                        sheetState = ResultSheetState.Scanned(
                            content = parsed,
                            multiQrCount = 1,
                            fromHistory = false,
                            historyItem = savedItem,
                        ),
                    )
                }
            }
            if (historyLoadedOnce) {
                refreshHistory()
            }
        }
    }

    fun decodeImageUri(
        contentResolver: ContentResolver,
        uri: Uri,
        fromShare: Boolean,
        hasCameraPermission: Boolean,
        onQrFound: () -> Unit,
    ) {
        imageDecodeJob?.cancel()
        val generation = ++imageDecodeGeneration

        _uiState.update {
            it.copy(
                screen = if (fromShare) AppScreen.Scanner else it.screen,
                isDecodingImage = true,
                launchedFromShareWithoutPermission = if (fromShare) !hasCameraPermission else it.launchedFromShareWithoutPermission,
            )
        }

        imageDecodeJob = viewModelScope.launch {
            val loadingJob = launch {
                delay(300L)
                if (imageDecodeGeneration == generation) {
                    _uiState.update { current ->
                        if (current.isDecodingImage) current.copy(sheetState = ResultSheetState.DecodingImage) else current
                    }
                }
            }

            val result = runCatching { imageFileDecoder.decodeUri(contentResolver, uri) }
                .getOrElse { ImageDecodeResult.Unreadable }
            loadingJob.cancel()

            if (imageDecodeGeneration != generation) return@launch

            when (result) {
                is ImageDecodeResult.Success -> {
                    val parsed = QrContentParser.parse(result.text)
                    val savedItem = runCatching { historyRepository.record(parsed) }.getOrNull()
                    if (imageDecodeGeneration != generation) return@launch
                    onQrFound()
                    _uiState.update {
                        it.copy(
                            isDecodingImage = false,
                            isScanLocked = true,
                            sheetState = ResultSheetState.Scanned(
                                content = parsed,
                                multiQrCount = result.totalDetectedCount,
                                fromHistory = false,
                                historyItem = savedItem,
                            ),
                        )
                    }
                    if (historyLoadedOnce) {
                        refreshHistory()
                    }
                }
                ImageDecodeResult.NoQrFound -> {
                    _uiState.update {
                        it.copy(
                            isDecodingImage = false,
                            isScanLocked = false,
                            sheetState = ResultSheetState.ImageError(unreadable = false),
                        )
                    }
                }
                ImageDecodeResult.Unreadable -> {
                    _uiState.update {
                        it.copy(
                            isDecodingImage = false,
                            isScanLocked = false,
                            sheetState = ResultSheetState.ImageError(unreadable = true),
                        )
                    }
                }
            }
        }
    }

    fun dismissSheet() {
        // Cancel any in-flight image decode so dismissed loading sheets never resurrect
        imageDecodeGeneration++
        imageDecodeJob?.cancel()
        imageDecodeJob = null

        val wasOnScanner = _uiState.value.screen == AppScreen.Scanner
        if (wasOnScanner) {
            synchronized(scanGuardLock) {
                val now = SystemClock.uptimeMillis()
                resumeScanningAfterUptimeMs = now + 300L
                if (suppressedRawText != null) {
                    suppressedLastSeenUptimeMs = now
                }
            }
        }
        _uiState.update {
            it.copy(
                sheetState = null,
                isScanLocked = false,
                isDecodingImage = false,
                launchedFromShareWithoutPermission = false,
            )
        }
    }

    fun markNoAppFound() {
        _uiState.update { state ->
            val currentSheet = state.sheetState
            if (currentSheet is ResultSheetState.Scanned) {
                state.copy(sheetState = currentSheet.copy(noAppFound = true))
            } else {
                state
            }
        }
    }

    fun openHistory() {
        imageDecodeGeneration++
        imageDecodeJob?.cancel()
        imageDecodeJob = null
        lastDeletedItem = null
        _uiState.update {
            it.copy(
                screen = AppScreen.History,
                sheetState = null,
                isScanLocked = false,
                isDecodingImage = false,
                hasPendingUndo = false,
            )
        }
        refreshHistory()
    }

    fun closeHistory() {
        lastDeletedItem = null
        synchronized(scanGuardLock) {
            val now = SystemClock.uptimeMillis()
            resumeScanningAfterUptimeMs = now + 300L
            if (suppressedRawText != null) {
                suppressedLastSeenUptimeMs = now
            }
        }
        _uiState.update {
            it.copy(
                screen = AppScreen.Scanner,
                sheetState = null,
                isScanLocked = false,
                isDecodingImage = false,
                showClearHistoryDialog = false,
                hasPendingUndo = false,
            )
        }
    }

    fun refreshHistory() {
        viewModelScope.launch {
            val items = runCatching { historyRepository.getAll() }.getOrElse { emptyList() }
            historyLoadedOnce = true
            _uiState.update { it.copy(historyItems = items) }
        }
    }

    fun openHistoryItem(item: HistoryItem) {
        val cardContent = historyRepository.toCardContent(item)
        val sheet = when (cardContent) {
            is HistoryCardContent.Full -> ResultSheetState.Scanned(
                content = cardContent.content,
                multiQrCount = 1,
                fromHistory = true,
                historyItem = item,
            )
            is HistoryCardContent.FidoCleared,
            is HistoryCardContent.OtpSummary,
            is HistoryCardContent.WifiSummary -> ResultSheetState.HistorySummary(
                summary = cardContent,
                historyItem = item,
            )
        }
        _uiState.update { it.copy(sheetState = sheet) }
    }

    fun deleteHistoryItem(item: HistoryItem, closeCardIfOpen: Boolean = false) {
        lastDeletedItem = item
        viewModelScope.launch {
            runCatching { historyRepository.delete(item) }
            val updated = runCatching { historyRepository.getAll() }.getOrElse { emptyList() }
            _uiState.update { state ->
                state.copy(
                    historyItems = updated,
                    sheetState = if (closeCardIfOpen) null else state.sheetState,
                    undoEventId = state.undoEventId + 1L,
                    hasPendingUndo = true,
                )
            }
        }
    }

    fun undoLastDelete() {
        val item = lastDeletedItem ?: return
        lastDeletedItem = null
        viewModelScope.launch {
            runCatching { historyRepository.restore(item) }
            val updated = runCatching { historyRepository.getAll() }.getOrElse { emptyList() }
            _uiState.update {
                it.copy(
                    historyItems = updated,
                    hasPendingUndo = false,
                )
            }
        }
    }

    fun clearUndoBuffer() {
        lastDeletedItem = null
        _uiState.update { it.copy(hasPendingUndo = false) }
    }

    fun requestClearHistoryConfirmation() {
        _uiState.update { it.copy(showClearHistoryDialog = true) }
    }

    fun dismissClearHistoryConfirmation() {
        _uiState.update { it.copy(showClearHistoryDialog = false) }
    }

    fun confirmClearAllHistory() {
        lastDeletedItem = null
        viewModelScope.launch {
            runCatching { historyRepository.clearAll() }
            _uiState.update {
                it.copy(
                    historyItems = emptyList(),
                    showClearHistoryDialog = false,
                    hasPendingUndo = false,
                )
            }
        }
    }

    companion object {
        private const val SAME_CODE_ABSENCE_MS = 1000L
        private const val FRAME_GAP_RESET_MS = 500L
        const val ACCIDENTAL_TAP_GUARD_MS = 250L
    }
}
