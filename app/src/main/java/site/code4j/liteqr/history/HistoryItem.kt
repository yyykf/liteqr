package site.code4j.liteqr.history

import site.code4j.liteqr.content.QrContent

enum class HistoryKind {
    FIDO,
    WEB_URL,
    OTP,
    WIFI,
    APP_LINK,
    DANGEROUS,
    PLAIN_TEXT,
}

data class HistoryItem(
    val id: Long,
    val dedupKey: String,
    val kind: HistoryKind,
    val storedRaw: String?,
    val primaryTitle: String,
    val secondarySubtitle: String,
    val metaPayload: String?,
    val scannedAtMillis: Long,
    val ephemeralFidoRaw: String? = null,
) {
    val hasActiveFidoRaw: Boolean
        get() = kind == HistoryKind.FIDO && !ephemeralFidoRaw.isNullOrBlank()

    fun effectiveSubtitle(): String {
        return if (kind == HistoryKind.FIDO && ephemeralFidoRaw.isNullOrBlank()) {
            "原文已清除"
        } else {
            secondarySubtitle
        }
    }
}

sealed interface HistoryCardContent {
    data class Full(val content: QrContent) : HistoryCardContent
    data class FidoCleared(val scannedAtMillis: Long) : HistoryCardContent
    data class OtpSummary(
        val isMigration: Boolean,
        val serviceName: String,
        val account: String?,
        val paramSummary: String?,
    ) : HistoryCardContent
    data class WifiSummary(
        val ssid: String,
        val securityLabel: String,
        val isOpen: Boolean,
        val isHidden: Boolean,
    ) : HistoryCardContent
}
