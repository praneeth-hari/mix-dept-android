package app.aeri.mobile.system

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class AeriQuickSettingsTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "MIX DEPT"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        MediaControllerCommandHelper.dispatch(this, MediaCommand.TOGGLE)
    }
}
