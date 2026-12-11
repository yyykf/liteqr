package site.code4j.liteqr.launch

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import site.code4j.liteqr.content.QrContent
import java.security.MessageDigest

/**
 * Verifies Google Play services (com.google.android.gms) identity before forwarding
 * FIDO hybrid-transport URIs that carry a 16-byte session secret.
 */
object TrustedFidoResolver {
    private const val GMS_PACKAGE = "com.google.android.gms"

    // Official Google GMS release certificate SHA-256 (uppercase hex, no colons)
    private val TRUSTED_GMS_SHA256 = setOf(
        "F0FD6C5B410F25CB25C3B53346C8972FAE30F8EE7411DF910480AD6B2D60DB83",
    )

    fun launchTrustedFido(activity: Activity, fido: QrContent.Fido): DispatchResult {
        if (!isTrustedGmsInstalled(activity.packageManager)) {
            return DispatchResult.NoAppFound
        }

        // Spec generates uppercase FIDO:/; try canonical uppercase first on trusted GMS.
        val upperIntent = buildFidoIntent(fido.canonicalUpperUri)
        return try {
            activity.startActivity(upperIntent)
            DispatchResult.Launched
        } catch (_: ActivityNotFoundException) {
            // Only fall back to lowercase once against the exact same trusted package.
            val lowerIntent = buildFidoIntent(fido.fallbackLowerUri)
            try {
                activity.startActivity(lowerIntent)
                DispatchResult.Launched
            } catch (_: ActivityNotFoundException) {
                DispatchResult.NoAppFound
            } catch (_: SecurityException) {
                DispatchResult.NoAppFound
            }
        } catch (_: SecurityException) {
            DispatchResult.NoAppFound
        }
    }

    private fun buildFidoIntent(uriString: String): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            setPackage(GMS_PACKAGE)
            // Omit CATEGORY_BROWSABLE and FLAG_ACTIVITY_NEW_TASK per security review.
        }
    }

    fun isTrustedGmsInstalled(pm: PackageManager): Boolean {
        val packageInfo = getGmsPackageInfo(pm) ?: return false
        val appInfo = packageInfo.applicationInfo ?: return false
        if (!appInfo.enabled) return false

        val isSystemApp = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
            (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        if (!isSystemApp) return false

        val digests = extractCertSha256Digests(packageInfo)
        return digests.any { it in TRUSTED_GMS_SHA256 }
    }

    @Suppress("DEPRECATION")
    private fun getGmsPackageInfo(pm: PackageManager): PackageInfo? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    GMS_PACKAGE,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(GMS_PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                pm.getPackageInfo(GMS_PACKAGE, PackageManager.GET_SIGNATURES)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha256Digests(packageInfo: PackageInfo): Set<String> {
        val rawSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            packageInfo.signatures
        } ?: return emptySet()

        return rawSignatures.mapNotNull { signature ->
            try {
                val digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                digest.joinToString("") { "%02X".format(it) }
            } catch (_: Exception) {
                null
            }
        }.toSet()
    }
}
