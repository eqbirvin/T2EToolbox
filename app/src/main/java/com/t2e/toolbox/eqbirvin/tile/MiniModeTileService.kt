package com.t2e.toolbox.eqbirvin.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.t2e.toolbox.eqbirvin.T2EApplication
import com.t2e.toolbox.eqbirvin.data.MiniModeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Quick Settings tile that turns Mini Mode on or off. */
class MiniModeTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listeningJob: Job? = null

    private val repo: MiniModeRepository
        get() = (application as T2EApplication).miniModeRepository

    override fun onStartListening() {
        super.onStartListening()
        listeningJob?.cancel()
        listeningJob = serviceScope.launch {
            combine(repo.isActive, repo.settings.ratio, repo.settings.lastResult) { active, ratio, last ->
                Triple(active, ratio, last)
            }.collect { (active, ratio, last) ->
                val tile = qsTile ?: return@collect
                tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = when {
                    last != null && !last.success -> "Failed"
                    else -> ratio.label
                }
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listeningJob?.cancel()
        listeningJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val turnOn = !repo.isActive.value
        serviceScope.launch {
            repo.setOn(turnOn)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
