package com.powermote.app

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Quick Settings tile base: one tap sends [tileAction] to the saved PC. */
abstract class ActionTileService : TileService() {
    protected abstract val tileAction: PcAction

    @get:StringRes
    protected abstract val tileLabel: Int

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = getString(tileLabel)
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val target = SettingsStore(this).load()
        if (!target.isValid) {
            Toast.makeText(applicationContext, "Open PowerMote and connect your PC first.", Toast.LENGTH_LONG).show()
            return
        }
        if (qsTile?.state == Tile.STATE_ACTIVE) return
        qsTile?.apply {
            label = getString(tileLabel)
            state = Tile.STATE_ACTIVE
            updateTile()
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) { PcClient.send(target, tileAction) }
            val message = when (result) {
                is PcResult.Ok -> tileAction.successText
                is PcResult.Error -> result.message
            }
            Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                updateTile()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** "Sleep PC" tile. */
class SleepTileService : ActionTileService() {
    override val tileAction: PcAction = PcAction.SLEEP
    override val tileLabel: Int = R.string.tile_label
}

/** "Lock PC" tile. */
class LockTileService : ActionTileService() {
    override val tileAction: PcAction = PcAction.LOCK
    override val tileLabel: Int = R.string.tile_label_lock
}
