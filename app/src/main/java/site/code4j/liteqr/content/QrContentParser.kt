package site.code4j.liteqr.content

import java.net.IDN
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object QrContentParser {
    private const val MAX_FIDO_DIGITS = 512
    private val FIDO_REGEX = Regex("^fido:/([0-9]{1,$MAX_FIDO_DIGITS})$", RegexOption.IGNORE_CASE)
    private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$", setOf(RegexOption.DOT_MATCHES_ALL))
    private val IPV4_REGEX = Regex("^(?:[0-9]{1,3}\\.){3}[0-9]{1,3}$")
    private val DNS_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")
    private val IPV6_CHARS_REGEX = Regex("^[0-9a-fA-F:.]+$")
    private val DANGEROUS_SCHEMES = setOf("file", "content", "javascript", "data", "intent")

    fun parse(rawInput: String): QrContent {
        val raw = rawInput.trim()
        if (raw.isEmpty()) {
            return QrContent.PlainText(rawInput)
        }

        // 1. FIDO:/... (strict shape: single slash + non-empty ASCII digits, bounded length)
        parseFido(raw)?.let { return it }

        // 2. Wi-Fi QR (WIFI:T:...;S:...;P:...;H:...;;)
        if (raw.startsWith("WIFI:", ignoreCase = true)) {
            parseWifi(raw)?.let { return it }
            return QrContent.PlainText(raw)
        }

        // 3. Scheme-based URI classification
        val schemeMatch = SCHEME_REGEX.matchEntire(raw)
        if (schemeMatch != null) {
            val scheme = schemeMatch.groupValues[1].lowercase()
            val rest = schemeMatch.groupValues[2]

            if (scheme in DANGEROUS_SCHEMES) {
                return QrContent.Dangerous(rawValue = raw, scheme = scheme)
            }

            // Reject control chars in any actionable URI
            if (containsControlChar(raw)) {
                return QrContent.PlainText(raw)
            }

            return when (scheme) {
                "http", "https" -> parseWebUrl(raw, scheme) ?: QrContent.PlainText(raw)
                "otpauth" -> parseOtpAuth(raw, rest) ?: parseAppLink(raw, scheme, rest)
                "otpauth-migration" -> QrContent.Otp(
                    rawValue = raw,
                    isMigration = true,
                    otpType = null,
                    issuer = null,
                    account = null,
                    secret = null,
                    digits = null,
                    period = null,
                    algorithm = null,
                )
                "fido" -> QrContent.PlainText(raw) // Malformed FIDO URI (e.g. FIDO:// or query) never enters auth flow
                else -> parseAppLink(raw, scheme, rest)
            }
        }

        return QrContent.PlainText(raw)
    }

    private fun parseFido(raw: String): QrContent.Fido? {
        val match = FIDO_REGEX.matchEntire(raw) ?: return null
        val digits = match.groupValues[1]
        val canonicalUpper = "FIDO:/$digits"
        val fallbackLower = "fido:/$digits"
        val preview = formatFidoPreview(canonicalUpper)
        return QrContent.Fido(
            rawValue = raw,
            canonicalUpperUri = canonicalUpper,
            fallbackLowerUri = fallbackLower,
            payloadPreview = preview,
        )
    }

    fun formatFidoPreview(uri: String): String {
        return if (uri.length > 24) {
            "${uri.take(16)}…${uri.takeLast(5)}"
        } else {
            uri
        }
    }

    private fun parseWebUrl(raw: String, scheme: String): QrContent.WebUrl? {
        if (!raw.substring(scheme.length + 1).startsWith("//")) return null

        val afterSlashes = raw.substring(scheme.length + 3)
        val authorityEnd = afterSlashes.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it == -1) afterSlashes.length else it
        }
        val rawAuthority = afterSlashes.substring(0, authorityEnd)
        // Reject backslashes and fullwidth path/backslash delimiters anywhere in authority (parser confusion vectors)
        if (rawAuthority.isEmpty() ||
            rawAuthority.contains('\\') ||
            rawAuthority.contains('\uFF3C') ||
            rawAuthority.contains('\uFF0F')
        ) {
            return null
        }

        val hasUserInfo = rawAuthority.contains('@')
        val hostPortPart = if (hasUserInfo) rawAuthority.substringAfterLast('@') else rawAuthority
        if (hostPortPart.isEmpty()) return null

        val parsedHost: String
        val parsedPort: Int?
        if (hostPortPart.startsWith("[")) {
            val closeIdx = hostPortPart.indexOf(']')
            if (closeIdx <= 1) return null
            parsedHost = hostPortPart.substring(0, closeIdx + 1)
            val portSuffix = hostPortPart.substring(closeIdx + 1)
            parsedPort = when {
                portSuffix.isEmpty() -> null
                portSuffix.startsWith(":") -> portSuffix.substring(1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                else -> return null
            }
        } else {
            val firstColonIdx = hostPortPart.indexOf(':')
            val lastColonIdx = hostPortPart.lastIndexOf(':')
            // Reject multiple colons outside IPv6 brackets (e.g. evil.com:80:443)
            if (firstColonIdx != lastColonIdx) return null
            if (firstColonIdx != -1) {
                parsedHost = hostPortPart.substring(0, firstColonIdx)
                val portStr = hostPortPart.substring(firstColonIdx + 1)
                parsedPort = if (portStr.isEmpty()) null else portStr.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else {
                parsedHost = hostPortPart
                parsedPort = null
            }
        }

        if (parsedHost.isBlank() || parsedHost.any { it.isWhitespace() }) return null

        val isIpv6 = parsedHost.startsWith("[") && parsedHost.endsWith("]")
        if (isIpv6 && !isValidIpv6Bracketed(parsedHost)) return null
        val isIpv4 = !isIpv6 && isValidIpv4(parsedHost)
        val isIpHost = isIpv4 || isIpv6

        val asciiHost: String
        val unicodeHost: String?
        val isIdn: Boolean
        if (isIpHost) {
            asciiHost = parsedHost.lowercase()
            unicodeHost = null
            isIdn = false
        } else {
            // USE_STD3_ASCII_RULES blocks fullwidth '/', '@', '\', '?', '#' from normalizing into URL delimiters
            asciiHost = try {
                IDN.toASCII(parsedHost, IDN.USE_STD3_ASCII_RULES).lowercase()
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (!isValidDnsHost(asciiHost)) {
                return null
            }
            val decodedUnicode = try {
                IDN.toUnicode(asciiHost, IDN.USE_STD3_ASCII_RULES)
            } catch (_: IllegalArgumentException) {
                asciiHost
            }
            val hasNonAscii = parsedHost.any { it.code > 127 }
            val hasPunycodeLabel = asciiHost.split('.').any { it.startsWith("xn--") }
            isIdn = hasNonAscii || hasPunycodeLabel
            unicodeHost = if (isIdn && !decodedUnicode.equals(asciiHost, ignoreCase = true)) {
                decodedUnicode
            } else {
                null
            }
        }

        val pathAndQuery = afterSlashes.substring(authorityEnd)
        val normalizedAuthority = buildString {
            if (hasUserInfo) {
                append(rawAuthority.substringBeforeLast('@'))
                append('@')
            }
            append(asciiHost)
            if (parsedPort != null) {
                append(':')
                append(parsedPort)
            }
        }
        val normalizedUrl = "$scheme://$normalizedAuthority$pathAndQuery"

        return QrContent.WebUrl(
            rawValue = raw,
            normalizedUrl = normalizedUrl,
            scheme = scheme,
            asciiHost = asciiHost,
            unicodeHost = unicodeHost,
            port = parsedPort,
            hasUserInfo = hasUserInfo,
            isIpHost = isIpHost,
            isIdn = isIdn,
            isHttpUnencrypted = scheme == "http",
            pathAndQueryPreview = pathAndQuery.ifBlank { "/" },
        )
    }

    private fun isValidDnsHost(asciiHost: String): Boolean {
        if (asciiHost.isEmpty() || asciiHost.length > 253) return false
        if (asciiHost.startsWith(".") || asciiHost.endsWith(".") || asciiHost.contains("..")) return false
        val labels = asciiHost.split('.')
        return labels.all { label -> DNS_LABEL_REGEX.matches(label) }
    }

    private fun isValidIpv4(host: String): Boolean {
        if (!IPV4_REGEX.matches(host)) return false
        return host.split('.').all { part ->
            val num = part.toIntOrNull() ?: return false
            num in 0..255
        }
    }

    private fun isValidIpv6Bracketed(bracketed: String): Boolean {
        val inner = bracketed.substring(1, bracketed.length - 1)
        if (inner.isEmpty() || !inner.contains(':') || !IPV6_CHARS_REGEX.matches(inner)) return false
        return runCatching { InetAddress.getByName(inner) is Inet6Address }.getOrDefault(false)
    }

    /**
     * Tolerant parser for real-world otpauth:// QR codes that frequently contain unencoded spaces
     * or '+' in labels/issuers (which strict java.net.URI rejects). Any otpauth URI carrying a
     * non-empty secret= ALWAYS stays in QrContent.Otp so secrets never fall back into AppLink storage.
     */
    private fun parseOtpAuth(raw: String, rest: String): QrContent.Otp? {
        if (!rest.startsWith("//")) return null
        val afterSlashes = rest.substring(2)
        val withoutFragment = afterSlashes.substringBefore('#')
        val queryIdx = withoutFragment.indexOf('?')
        val authorityAndPath = if (queryIdx == -1) withoutFragment else withoutFragment.substring(0, queryIdx)
        val rawQuery = if (queryIdx == -1) null else withoutFragment.substring(queryIdx + 1)

        val queryParams = parseQueryParams(rawQuery)
        val secret = queryParams["secret"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        val slashIdx = authorityAndPath.indexOf('/')
        val rawType = (if (slashIdx == -1) authorityAndPath else authorityAndPath.substring(0, slashIdx))
            .trim()
            .lowercase()
        val otpType = when (rawType) {
            "totp", "hotp" -> rawType
            else -> rawType.takeIf { it.isNotBlank() } ?: "totp"
        }

        val rawLabelPath = if (slashIdx == -1) "" else authorityAndPath.substring(slashIdx + 1)
        val decodedLabel = percentDecode(rawLabelPath)
        val labelIssuer: String?
        val account: String?
        val colonIdx = decodedLabel.indexOf(':')
        if (colonIdx != -1) {
            labelIssuer = decodedLabel.substring(0, colonIdx).trim().takeIf { it.isNotEmpty() }
            account = decodedLabel.substring(colonIdx + 1).trim().takeIf { it.isNotEmpty() }
        } else {
            labelIssuer = null
            account = decodedLabel.trim().takeIf { it.isNotEmpty() }
        }
        val paramIssuer = queryParams["issuer"]?.trim()?.takeIf { it.isNotEmpty() }
        val issuer = paramIssuer ?: labelIssuer

        val digits = queryParams["digits"]?.toIntOrNull()?.takeIf { it in 4..10 }
        val period = queryParams["period"]?.toIntOrNull()?.takeIf { it in 5..300 }
        val algorithm = queryParams["algorithm"]?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

        return QrContent.Otp(
            rawValue = raw,
            isMigration = false,
            otpType = otpType,
            issuer = issuer,
            account = account,
            secret = secret,
            digits = digits,
            period = period,
            algorithm = algorithm,
        )
    }

    private fun parseWifi(raw: String): QrContent.Wifi? {
        val body = raw.substring(5)
        val fields = mutableMapOf<String, String>()
        var idx = 0
        while (idx < body.length) {
            if (body[idx] == ';') {
                idx++
                continue
            }
            val colonIdx = body.indexOf(':', idx)
            if (colonIdx == -1) break
            val key = body.substring(idx, colonIdx).uppercase()
            val valueBuilder = StringBuilder()
            var cur = colonIdx + 1
            while (cur < body.length) {
                val ch = body[cur]
                if (ch == '\\' && cur + 1 < body.length) {
                    valueBuilder.append(body[cur + 1])
                    cur += 2
                } else if (ch == ';') {
                    cur++
                    break
                } else {
                    valueBuilder.append(ch)
                    cur++
                }
            }
            fields[key] = valueBuilder.toString()
            idx = cur
        }

        val ssid = fields["S"]?.takeIf { it.isNotEmpty() } ?: return null
        val password = fields["P"]?.takeIf { it.isNotEmpty() }
        val rawType = fields["T"]?.uppercase().orEmpty()
        val security = when {
            rawType == "SAE" -> QrContent.WifiSecurity.WPA3
            rawType.startsWith("WPA") -> QrContent.WifiSecurity.WPA
            rawType == "WEP" -> QrContent.WifiSecurity.WEP
            rawType == "NOPASS" || rawType.isEmpty() -> {
                if (password.isNullOrEmpty()) QrContent.WifiSecurity.OPEN else QrContent.WifiSecurity.WPA
            }
            else -> QrContent.WifiSecurity.WPA
        }
        val isHidden = fields["H"]?.equals("true", ignoreCase = true) == true

        return QrContent.Wifi(
            rawValue = raw,
            ssid = ssid,
            password = if (security == QrContent.WifiSecurity.OPEN) null else password,
            security = security,
            isHidden = isHidden,
        )
    }

    private fun parseAppLink(raw: String, scheme: String, rest: String): QrContent {
        if (rest.isBlank()) return QrContent.PlainText(raw)
        return when (scheme) {
            "tel" -> {
                val number = percentDecode(rest.removePrefix("//")).trim()
                if (number.isEmpty()) QrContent.PlainText(raw)
                else QrContent.AppLink(raw, scheme, QrContent.AppLinkKind.TEL, number)
            }
            "mailto" -> {
                val address = percentDecode(rest.substringBefore('?')).trim()
                if (address.isEmpty()) QrContent.PlainText(raw)
                else QrContent.AppLink(raw, scheme, QrContent.AppLinkKind.MAILTO, address)
            }
            "sms", "smsto" -> {
                val target = percentDecode(rest.substringBefore('?').substringBefore(':')).trim()
                if (target.isEmpty()) QrContent.PlainText(raw)
                else QrContent.AppLink(raw, scheme, QrContent.AppLinkKind.SMS, target)
            }
            "geo" -> {
                val coords = rest.substringBefore('?').trim()
                if (coords.isEmpty()) QrContent.PlainText(raw)
                else QrContent.AppLink(raw, scheme, QrContent.AppLinkKind.GEO, "地图位置 · $coords")
            }
            else -> {
                if (!rest.startsWith("//") && !rest.startsWith("/")) {
                    return QrContent.PlainText(raw)
                }
                QrContent.AppLink(
                    rawValue = raw,
                    scheme = scheme,
                    kind = QrContent.AppLinkKind.GENERIC,
                    displayTitle = "$scheme 链接",
                )
            }
        }
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            if (eqIdx == -1) {
                result[percentDecode(pair).lowercase()] = ""
            } else {
                val key = percentDecode(pair.substring(0, eqIdx)).lowercase()
                val value = urlDecode(pair.substring(eqIdx + 1))
                result[key] = value
            }
        }
        return result
    }

    private fun urlDecode(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    /**
     * RFC 3986 percent-decoding that preserves literal '+' (critical for tel:+86..., mailto:a+b@..., otpauth labels).
     */
    private fun percentDecode(value: String): String {
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    private fun containsControlChar(value: String): Boolean {
        return value.any { ch -> ch.code < 0x20 || ch.code == 0x7F }
    }
}
