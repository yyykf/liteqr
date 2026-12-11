package site.code4j.liteqr.content

sealed interface QrContent {
    val rawValue: String

    data class Fido(
        override val rawValue: String,
        val canonicalUpperUri: String,
        val fallbackLowerUri: String,
        val payloadPreview: String,
    ) : QrContent

    data class WebUrl(
        override val rawValue: String,
        val normalizedUrl: String,
        val scheme: String,
        val asciiHost: String,
        val unicodeHost: String?,
        val port: Int?,
        val hasUserInfo: Boolean,
        val isIpHost: Boolean,
        val isIdn: Boolean,
        val isHttpUnencrypted: Boolean,
        val pathAndQueryPreview: String,
    ) : QrContent {
        val displayHostWithPort: String
            get() = if (port != null && !isDefaultPort(scheme, port)) "$asciiHost:$port" else asciiHost

        private fun isDefaultPort(scheme: String, port: Int): Boolean {
            return (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        }
    }

    data class Otp(
        override val rawValue: String,
        val isMigration: Boolean,
        val otpType: String?,
        val issuer: String?,
        val account: String?,
        val secret: String?,
        val digits: Int?,
        val period: Int?,
        val algorithm: String?,
    ) : QrContent {
        val displayServiceName: String
            get() = when {
                isMigration -> "验证器迁移数据"
                !issuer.isNullOrBlank() -> issuer
                else -> "未知服务"
            }

        val parameterSummary: String?
            get() {
                if (isMigration) return null
                val typeLabel = (otpType ?: "totp").uppercase()
                val digitLabel = "${digits ?: 6} 位"
                return if (typeLabel == "TOTP") {
                    "$typeLabel · $digitLabel · ${period ?: 30} 秒"
                } else {
                    "$typeLabel · $digitLabel"
                }
            }
    }

    enum class WifiSecurity(val displayLabel: String) {
        WPA("WPA / WPA2 / WPA3"),
        WPA3("WPA3"),
        WEP("WEP（不安全）"),
        OPEN("开放网络"),
    }

    data class Wifi(
        override val rawValue: String,
        val ssid: String,
        val password: String?,
        val security: WifiSecurity,
        val isHidden: Boolean,
    ) : QrContent {
        val isOpen: Boolean
            get() = security == WifiSecurity.OPEN || password.isNullOrEmpty()
    }

    enum class AppLinkKind {
        TEL,
        MAILTO,
        SMS,
        GEO,
        GENERIC,
    }

    data class AppLink(
        override val rawValue: String,
        val scheme: String,
        val kind: AppLinkKind,
        val displayTitle: String,
    ) : QrContent

    data class Dangerous(
        override val rawValue: String,
        val scheme: String,
    ) : QrContent

    data class PlainText(
        override val rawValue: String,
    ) : QrContent
}
