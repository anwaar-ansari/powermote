package com.powermote.app

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Smart" Quick Settings tile: pings the saved PC when the panel opens and
 * offers Sleep when it is online, Wake-on-LAN when it is offline.
 */
class SmartTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var lastOnline: Boolean? = null

    @Volatile
    private var busy: Boolean = false

    override fun onStartListening() {
        super.onStartListening()
        applyTile(lastOnline)
        refresh()
    }

    private fun refresh() {
        scope.launch {
            val target = SettingsStore(this@SmartTileService).load()
            if (!target.isValid) {
                lastOnline = null
                applyTile(null, "Open PowerMote to set up")
                return@launch
            }
            val online = withContext(Dispatchers.IO) { PcClient.ping(target) is PcResult.Ok }
            lastOnline = online
            applyTile(online)
        }
    }

    private fun applyTile(online: Boolean?, overrideSubtitle: String? = null) {
        val tile = qsTile ?: return
        tile.label = when (online) {
            true -> "Sleep PC"
            false -> "Wake PC"
            null -> "PowerMote"
        }
        tile.state = if (online == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = overrideSubtitle ?: when (online) {
                true -> "Tap to put the PC to sleep"
                false -> "Tap to send Wake-on-LAN"
                null -> "Checking the PC…"
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (busy) return
        busy = true
        scope.launch {
            try {
                val target = SettingsStore(this@SmartTileService).load()
                if (!target.isValid) {
                    Toast.makeText(applicationContext, "Open PowerMote and connect your PC first.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val online = lastOnline
                    ?: withContext(Dispatchers.IO) { PcClient.ping(target) is PcResult.Ok }
                val message: String
                if (online) {
                    val result = withContext(Dispatchers.IO) { PcClient.send(target, PcAction.SLEEP) }
                    message = when (result) {
                        is PcResult.Ok -> PcAction.SLEEP.successText
                        is PcResult.Error -> result.message
                    }
                    lastOnline = false
                } else {
                    if (target.mac.isNullOrBlank()) {
                        message = "PC looks offline and no Wake-on-LAN MAC is saved. Connect once while the PC is on."
                    } else {
                        val result = withContext(Dispatchers.IO) { PcClient.wake(target.mac) }
                        message = when (result) {
                            is PcResult.Ok -> "Wake packet sent. Your PC should start waking up."
                            is PcResult.Error -> result.message
                        }
                        lastOnline = false
                    }
                }
                Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
                applyTile(lastOnline)
                if (!online) refresh()
            } finally {
                busy = false
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
