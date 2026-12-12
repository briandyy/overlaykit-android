package dev.overlaykit.panel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.overlaykit.OverlayHostService

/** One-line entry point for the host game. */
object PanelLauncher {
    /**
     * Starts the panel. Returns null on success, or a message to show the user.
     * The overlay permission is requested first when it is still missing.
     */
    fun start(context: Context): String? {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return "Allow \"Display over other apps\", then tap again"
        }
        return OverlayHostService.start(context, PanelService::class.java)
    }

    fun stop(context: Context) {
        OverlayHostService.send(context, PanelService::class.java, OverlayHostService.ACTION_STOP)
    }
}
