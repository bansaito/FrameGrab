package com.example.focuslauncher

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** ปุ่ม "โฟกัส" ในแผงควบคุม (ปัดลงจากขอบบน) */
class FocusTileService : TileService() {

    override fun onStartListening() = update()

    override fun onClick() {
        FocusPrefs.setFocusOn(this, !FocusPrefs.isFocusOn(this))
        update()
    }

    private fun update() {
        qsTile?.apply {
            state = if (FocusPrefs.isFocusOn(this@FocusTileService)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = "โฟกัส"
            icon = android.graphics.drawable.Icon.createWithResource(this@FocusTileService, R.drawable.ic_focus_tile)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                subtitle = if (state == Tile.STATE_ACTIVE) "เปิด" else "ปิด"
            }
            updateTile()
        }
    }
}
