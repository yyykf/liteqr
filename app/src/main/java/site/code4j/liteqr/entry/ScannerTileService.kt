package site.code4j.liteqr.entry

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import site.code4j.liteqr.MainActivity

/**
 * Standard Android Quick Settings Tile (Android 7.0+ across all OEMs).
 * - Always renders as INACTIVE (one-shot launch action, not a stateful toggle).
 * - Uses PendingIntent on Android 14+ (API 34+) as required by platform policy.
 * - Requires device unlock via unlockAndRun when triggered from lockscreen.
 */
class ScannerTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { launchScanner() }
        } else {
            launchScanner()
        }
    }

    private fun launchScanner() {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_LAUNCH_FROM_TILE
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQUEST_CODE_TILE_LAUNCH,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        const val ACTION_LAUNCH_FROM_TILE = "site.code4j.liteqr.action.LAUNCH_FROM_TILE"
        private const val REQUEST_CODE_TILE_LAUNCH = 1001
    }
}
