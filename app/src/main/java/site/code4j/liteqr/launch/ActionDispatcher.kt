package site.code4j.liteqr.launch

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import site.code4j.liteqr.content.QrContent

sealed interface DispatchResult {
    data object Launched : DispatchResult
    data object NoAppFound : DispatchResult
}

object ActionDispatcher {
    private const val EXTRA_IS_SENSITIVE_COMPAT = "android.content.extra.IS_SENSITIVE"

    fun dispatchPrimary(activity: Activity, content: QrContent): DispatchResult {
        return when (content) {
            is QrContent.Fido -> TrustedFidoResolver.launchTrustedFido(activity, content)
            is QrContent.WebUrl -> startSafeActivity(
                activity,
                Intent(Intent.ACTION_VIEW, Uri.parse(content.normalizedUrl)).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                },
            )
            is QrContent.Otp -> startSafeActivity(
                activity,
                Intent(Intent.ACTION_VIEW, Uri.parse(content.rawValue)),
            )
            is QrContent.Wifi -> openWifiSettings(activity)
            is QrContent.AppLink -> {
                val intent = when (content.kind) {
                    QrContent.AppLinkKind.TEL -> Intent(Intent.ACTION_DIAL, Uri.parse(content.rawValue))
                    QrContent.AppLinkKind.MAILTO,
                    QrContent.AppLinkKind.SMS -> Intent(Intent.ACTION_SENDTO, Uri.parse(content.rawValue))
                    QrContent.AppLinkKind.GEO -> Intent(Intent.ACTION_VIEW, Uri.parse(content.rawValue))
                    QrContent.AppLinkKind.GENERIC -> Intent(Intent.ACTION_VIEW, Uri.parse(content.rawValue)).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                    }
                }
                startSafeActivity(activity, intent)
            }
            is QrContent.Dangerous,
            is QrContent.PlainText -> DispatchResult.NoAppFound
        }
    }

    fun openWifiSettings(activity: Activity): DispatchResult {
        val wifiResult = startSafeActivity(activity, Intent(Settings.ACTION_WIFI_SETTINGS))
        if (wifiResult == DispatchResult.Launched) return wifiResult
        return startSafeActivity(activity, Intent(Settings.ACTION_SETTINGS))
    }

    fun openAppDetailsSettings(activity: Activity) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", activity.packageName, null)
        }
        startSafeActivity(activity, intent)
    }

    fun copyToClipboard(
        context: Context,
        label: String,
        text: String,
        isSensitive: Boolean,
    ) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (isSensitive) {
            val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ClipDescription.EXTRA_IS_SENSITIVE
            } else {
                EXTRA_IS_SENSITIVE_COMPAT
            }
            clip.description.extras = PersistableBundle().apply {
                putBoolean(key, true)
            }
        }
        clipboard.setPrimaryClip(clip)
    }

    private fun startSafeActivity(activity: Activity, intent: Intent): DispatchResult {
        return try {
            activity.startActivity(intent)
            DispatchResult.Launched
        } catch (_: ActivityNotFoundException) {
            DispatchResult.NoAppFound
        } catch (_: SecurityException) {
            DispatchResult.NoAppFound
        }
    }
}
