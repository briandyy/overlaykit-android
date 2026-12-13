package dev.overlaykit.panel

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.overlaykit.OverlayHostService

/**
 * Android creates declared providers at process start, before Application.onCreate.
 * Starting the panel here means a game needs no smali edit at all: drop the dex in,
 * declare this provider, and the menu is up when the game opens.
 */
class PanelBootProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val context = context ?: return false
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) return true
        // Foreground service start can be refused when the process is born in the
        // background; the user opens the game so this normally succeeds.
        runCatching { OverlayHostService.start(context, PanelService::class.java) }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        /** Authority to declare in the host manifest, unique per package. */
        fun authority(context: Context): String = "${context.packageName}.overlaykit.panel"
    }
}
