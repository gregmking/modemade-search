package com.gregmking.modemade.search

import android.annotation.SuppressLint
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Opens the panel from the top of the screen. */
class AskTile : TileService() {
    private val settings get() = (application as SearchApp).settings

    override fun onTileAdded() { settings.hasTile = true }
    override fun onTileRemoved() { settings.hasTile = false }

    override fun onStartListening() {
        val tile = qsTile ?: return
        tile.state = Tile.STATE_ACTIVE
        tile.updateTile()
    }

    override fun onClick() = if (isLocked) unlockAndRun(::open) else open()

    @SuppressLint("StartActivityAndCollapseDeprecated") // Android 13 has no other way.
    @Suppress("DEPRECATION")
    private fun open() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startActivityAndCollapse(SearchActivity.pending(this))
        else startActivityAndCollapse(SearchActivity.intent(this))
    }

    internal companion object {
        /** Android asks first. [onAdded] is called if it is there afterwards. */
        fun add(context: Context, onAdded: () -> Unit) = context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, AskTile::class.java), context.getString(R.string.launcher_name), Icon.createWithResource(context, R.drawable.ic_search), context.mainExecutor,
        ) { if (it == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || it == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) onAdded() }
    }
}
