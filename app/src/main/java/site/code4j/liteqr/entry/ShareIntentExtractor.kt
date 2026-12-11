package site.code4j.liteqr.entry

import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Safely extracts a single external content:// image Uri from an ACTION_SEND share Intent.
 * Marks the Intent as consumed so configuration changes (e.g. rotation) do not re-trigger decoding.
 */
object ShareIntentExtractor {
    private const val EXTRA_CONSUMED = "site.code4j.liteqr.extra.SHARE_CONSUMED"

    fun extractNewSharedImageUri(intent: Intent?, ownPackageName: String): Uri? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_SEND) return null
        if (intent.getBooleanExtra(EXTRA_CONSUMED, false)) return null

        val mimeType = intent.type
        if (mimeType != null && !mimeType.startsWith("image/") && mimeType != "*/*") {
            return null
        }

        val streamUri = getStreamUri(intent) ?: intent.clipData
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.uri
            ?: return null

        // Mark consumed regardless of validation outcome to prevent repeated error cards on rotation
        intent.putExtra(EXTRA_CONSUMED, true)

        if (!isSafeExternalContentUri(streamUri, ownPackageName)) {
            return null
        }
        return streamUri
    }

    internal fun isSafeExternalContentUri(uri: Uri, ownPackageName: String): Boolean {
        if (!uri.scheme.equals("content", ignoreCase = true)) return false
        val rawAuthority = uri.authority?.takeIf { it.isNotBlank() } ?: return false
        // Strip Android multi-user authority prefix (e.g. "0@authority") before checking package ownership
        val authority = rawAuthority.substringAfterLast('@')
        if (authority.isBlank()) return false
        if (authority.equals(ownPackageName, ignoreCase = true) ||
            authority.startsWith("$ownPackageName.", ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun getStreamUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }
}
