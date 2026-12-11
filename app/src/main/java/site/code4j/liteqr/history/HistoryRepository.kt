package site.code4j.liteqr.history

import android.content.Context
import site.code4j.liteqr.content.QrContent
import site.code4j.liteqr.content.QrContentParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Serialized local history store with tiered retention:
 * - FIDO raw URIs live ONLY in process memory (re-openable after accidental dismiss, cleared on process death).
 * - OTP secrets and Wi-Fi passwords are NEVER persisted to SQLite (only redacted summaries are stored).
 * - Regular URLs, AppLinks, Dangerous texts, and PlainText are persisted up to 100 latest items.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryRepository(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    private val dbHelper by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        HistoryDatabaseHelper(context.applicationContext)
    }

    // In-memory only: maps dedupKey -> raw FIDO URI for quick reopen within current process
    private val ephemeralFidoCache = ConcurrentHashMap<String, String>()

    suspend fun getAll(): List<HistoryItem> = withContext(ioDispatcher) {
        dbHelper.queryAll().map { item ->
            if (item.kind == HistoryKind.FIDO) {
                item.copy(ephemeralFidoRaw = ephemeralFidoCache[item.dedupKey])
            } else {
                item
            }
        }
    }

    suspend fun record(content: QrContent, scannedAtMillis: Long = System.currentTimeMillis()): HistoryItem =
        withContext(ioDispatcher) {
            val prepared = prepareForStorage(content)
            if (content is QrContent.Fido) {
                ephemeralFidoCache[prepared.dedupKey] = content.rawValue
            }
            val newId = dbHelper.upsertAndTrim(
                dedupKey = prepared.dedupKey,
                kind = prepared.kind,
                storedRaw = prepared.storedRaw,
                primaryTitle = prepared.primaryTitle,
                secondarySubtitle = prepared.secondarySubtitle,
                metaPayload = prepared.metaPayload,
                scannedAtMillis = scannedAtMillis,
            )
            HistoryItem(
                id = newId,
                dedupKey = prepared.dedupKey,
                kind = prepared.kind,
                storedRaw = prepared.storedRaw,
                primaryTitle = prepared.primaryTitle,
                secondarySubtitle = prepared.secondarySubtitle,
                metaPayload = prepared.metaPayload,
                scannedAtMillis = scannedAtMillis,
                ephemeralFidoRaw = if (content is QrContent.Fido) content.rawValue else null,
            )
        }

    suspend fun delete(item: HistoryItem) = withContext(ioDispatcher) {
        dbHelper.deleteById(item.id)
        if (item.kind == HistoryKind.FIDO) {
            ephemeralFidoCache.remove(item.dedupKey)
        }
    }

    suspend fun restore(item: HistoryItem) = withContext(ioDispatcher) {
        if (item.kind == HistoryKind.FIDO && !item.ephemeralFidoRaw.isNullOrBlank()) {
            ephemeralFidoCache[item.dedupKey] = item.ephemeralFidoRaw
        }
        dbHelper.restoreItem(item)
    }

    suspend fun clearAll() = withContext(ioDispatcher) {
        ephemeralFidoCache.clear()
        dbHelper.clearAll()
    }

    fun toCardContent(item: HistoryItem): HistoryCardContent {
        return when (item.kind) {
            HistoryKind.FIDO -> {
                val raw = item.ephemeralFidoRaw ?: ephemeralFidoCache[item.dedupKey]
                if (!raw.isNullOrBlank()) {
                    HistoryCardContent.Full(QrContentParser.parse(raw))
                } else {
                    HistoryCardContent.FidoCleared(item.scannedAtMillis)
                }
            }
            HistoryKind.OTP -> decodeOtpSummary(item)
            HistoryKind.WIFI -> decodeWifiSummary(item)
            HistoryKind.WEB_URL,
            HistoryKind.APP_LINK,
            HistoryKind.DANGEROUS,
            HistoryKind.PLAIN_TEXT -> {
                val raw = item.storedRaw.orEmpty()
                HistoryCardContent.Full(QrContentParser.parse(raw))
            }
        }
    }

    internal data class PreparedRecord(
        val dedupKey: String,
        val kind: HistoryKind,
        val storedRaw: String?,
        val primaryTitle: String,
        val secondarySubtitle: String,
        val metaPayload: String?,
    )

    companion object {
        private const val META_SEP = "\u001F"
        private const val META_V2_PREFIX = "v2"

        internal fun sha256(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        internal fun prepareForStorage(content: QrContent): PreparedRecord {
            return when (content) {
                is QrContent.Fido -> PreparedRecord(
                    dedupKey = sha256("FIDO:${content.canonicalUpperUri}"),
                    kind = HistoryKind.FIDO,
                    storedRaw = null, // Never persisted to disk
                    primaryTitle = "",
                    secondarySubtitle = content.payloadPreview,
                    metaPayload = null,
                )
                is QrContent.WebUrl -> PreparedRecord(
                    dedupKey = sha256("WEB_URL:${content.rawValue}"),
                    kind = HistoryKind.WEB_URL,
                    storedRaw = content.rawValue,
                    primaryTitle = content.displayHostWithPort,
                    secondarySubtitle = content.pathAndQueryPreview,
                    metaPayload = null,
                )
                is QrContent.Otp -> {
                    val meta = listOf(
                        META_V2_PREFIX,
                        content.isMigration.toString(),
                        content.issuer.orEmpty(),
                        content.account.orEmpty(),
                        content.otpType.orEmpty(),
                        content.digits?.toString().orEmpty(),
                        content.period?.toString().orEmpty(),
                    ).joinToString(META_SEP)
                    // Never hash the raw TOTP secret into SQLite; deduplicate strictly by non-secret metadata
                    val otpDedupSource = if (content.isMigration) {
                        "OTP_MIGRATION:${UUID.randomUUID()}"
                    } else if (!content.issuer.isNullOrBlank() || !content.account.isNullOrBlank()) {
                        "OTP:${content.otpType.orEmpty()}:${content.issuer.orEmpty()}:${content.account.orEmpty()}"
                    } else {
                        "OTP_ANON:${UUID.randomUUID()}"
                    }
                    PreparedRecord(
                        dedupKey = sha256(otpDedupSource),
                        kind = HistoryKind.OTP,
                        storedRaw = null, // Secret is NEVER stored to disk
                        primaryTitle = content.issuer.orEmpty(),
                        secondarySubtitle = content.account.orEmpty(),
                        metaPayload = meta,
                    )
                }
                is QrContent.Wifi -> {
                    val meta = listOf(
                        content.ssid,
                        content.security.name,
                        content.isOpen.toString(),
                        content.isHidden.toString(),
                    ).joinToString(META_SEP)
                    PreparedRecord(
                        dedupKey = sha256("WIFI:${content.ssid}:${content.security.name}"),
                        kind = HistoryKind.WIFI,
                        storedRaw = null, // Password is NEVER stored to disk
                        primaryTitle = content.ssid,
                        secondarySubtitle = content.security.name,
                        metaPayload = meta,
                    )
                }
                is QrContent.AppLink -> PreparedRecord(
                    dedupKey = sha256("APP_LINK:${content.rawValue}"),
                    kind = HistoryKind.APP_LINK,
                    storedRaw = content.rawValue,
                    primaryTitle = content.targetLabel,
                    secondarySubtitle = content.rawValue.take(120),
                    metaPayload = null,
                )
                is QrContent.Dangerous -> PreparedRecord(
                    dedupKey = sha256("DANGEROUS:${content.rawValue}"),
                    kind = HistoryKind.DANGEROUS,
                    storedRaw = content.rawValue,
                    primaryTitle = content.scheme,
                    secondarySubtitle = content.rawValue.take(120),
                    metaPayload = null,
                )
                is QrContent.PlainText -> {
                    val lines = content.rawValue.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    val title = lines.firstOrNull()?.take(80) ?: content.rawValue.take(80)
                    val subtitle = lines.getOrNull(1)?.take(100).orEmpty()
                    PreparedRecord(
                        dedupKey = sha256("PLAIN_TEXT:${content.rawValue}"),
                        kind = HistoryKind.PLAIN_TEXT,
                        storedRaw = content.rawValue,
                        primaryTitle = title,
                        secondarySubtitle = subtitle,
                        metaPayload = null,
                    )
                }
            }
        }

        fun decodeOtpSummary(item: HistoryItem): HistoryCardContent.OtpSummary {
            val parts = item.metaPayload?.split(META_SEP).orEmpty()
            if (parts.firstOrNull() == META_V2_PREFIX) {
                return HistoryCardContent.OtpSummary(
                    isMigration = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: false,
                    issuer = parts.getOrNull(2)?.takeIf { it.isNotBlank() },
                    account = parts.getOrNull(3)?.takeIf { it.isNotBlank() },
                    otpType = parts.getOrNull(4)?.takeIf { it.isNotBlank() },
                    digits = parts.getOrNull(5)?.toIntOrNull(),
                    period = parts.getOrNull(6)?.toIntOrNull(),
                )
            }
            // Backward compatibility with v1 rows stored before full i18n
            val isMigration = parts.getOrNull(0)?.toBooleanStrictOrNull() ?: false
            val legacyName = parts.getOrNull(1)?.takeIf {
                it.isNotBlank() && it != "验证器迁移数据" && it != "未知服务" && it != "二步验证密钥"
            } ?: item.primaryTitle.takeIf {
                it.isNotBlank() && it != "验证器迁移数据" && it != "未知服务" && it != "二步验证密钥"
            }
            return HistoryCardContent.OtpSummary(
                isMigration = isMigration,
                issuer = legacyName,
                account = parts.getOrNull(2)?.takeIf { it.isNotBlank() },
                otpType = null,
                digits = null,
                period = null,
                legacyParamSummary = parts.getOrNull(3)?.takeIf { it.isNotBlank() },
            )
        }

        fun decodeWifiSummary(item: HistoryItem): HistoryCardContent.WifiSummary {
            val parts = item.metaPayload?.split(META_SEP).orEmpty()
            val rawSec = parts.getOrNull(1).orEmpty()
            val security = parseWifiSecurity(rawSec)
            val isOpen = parts.getOrNull(2)?.toBooleanStrictOrNull() ?: (security == QrContent.WifiSecurity.OPEN)
            return HistoryCardContent.WifiSummary(
                ssid = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: item.primaryTitle,
                security = security,
                isOpen = isOpen,
                isHidden = parts.getOrNull(3)?.toBooleanStrictOrNull() ?: false,
            )
        }

        private fun parseWifiSecurity(raw: String): QrContent.WifiSecurity {
            return when {
                raw.equals("WPA3", ignoreCase = true) -> QrContent.WifiSecurity.WPA3
                raw.equals("WEP", ignoreCase = true) || raw.startsWith("WEP", ignoreCase = true) -> QrContent.WifiSecurity.WEP
                raw.equals("OPEN", ignoreCase = true) || raw.contains("开放") -> QrContent.WifiSecurity.OPEN
                else -> QrContent.WifiSecurity.WPA
            }
        }
    }
}
