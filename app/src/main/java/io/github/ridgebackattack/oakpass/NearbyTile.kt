package io.github.ridgebackattack.oakpass

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.text.DateFormat
import java.util.Date

/** Schnelleinstellung „Laden-Hinweise“: ein Tipp pausiert die Hinweise für den Rest des Tages bzw. schaltet sie wieder ein. */
class NearbyTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        update()
    }

    override fun onClick() {
        super.onClick()
        val prefs = Prefs(this)
        if (!prefs.nearby) return
        if (prefs.nearbyPaused) Nearby.resume(this) else Nearby.pause(this, Nearby.endOfDay())
        update()
    }

    private fun update() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        tile.label = getString(R.string.nearby_tile)
        tile.state = when {
            !prefs.nearby -> Tile.STATE_UNAVAILABLE
            prefs.nearbyPaused -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) tile.subtitle = when {
            !prefs.nearby -> getString(R.string.nearby_tile_off)
            prefs.nearbyPaused -> pausedText(this)
            else -> getString(R.string.nearby_tile_on)
        }
        tile.updateTile()
    }

    companion object {
        fun refresh(ctx: Context) {
            runCatching { requestListeningState(ctx, ComponentName(ctx, NearbyTile::class.java)) }
        }

        /** „Pausiert bis 23:59“ bzw. „Pausiert“. */
        fun pausedText(ctx: Context): String {
            val until = Prefs(ctx).nearbyPauseUntil
            return if (until == Long.MAX_VALUE) ctx.getString(R.string.nearby_paused)
            else ctx.getString(R.string.nearby_paused_until, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until)))
        }
    }
}
