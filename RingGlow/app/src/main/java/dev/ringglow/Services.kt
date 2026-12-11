package dev.ringglow

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*

class App : Application() {
    val engine by lazy { LightPatternEngine(this, LedHardwareController().also { if (it.shizukuReady()) it.backend = Backend.Shizuku }) }
}
val Context.engine get() = (applicationContext as App).engine

fun Context.keepAlive() {
    runCatching { startForegroundService(Intent(this, LightService::class.java)) }
        .onFailure { Log.add("Background service blocked: $it") }
}

/** Keeps the process and CPU awake while a pattern runs. */
class LightService : Service() {
    private val scope = MainScope()
    private var watcher: Job? = null
    private val lock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ringglow:run") }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("run", "Ring light", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "run").setSmallIcon(android.R.drawable.star_on)
            .setContentTitle("Ring light is on").build())
        if (!lock.isHeld) lock.acquire()
        watcher?.cancel()
        watcher = scope.launch { engine.active.collect { if (it == null) stopSelf() } }
        return START_NOT_STICKY
    }
    override fun onDestroy() { scope.cancel(); if (lock.isHeld) lock.release() }
}

class RingTile : TileService() {
    override fun onStartListening() = render(engine.active.value != null)
    override fun onClick() {
        val turnOn = engine.active.value == null
        if (turnOn) { engine.start(engine.last()); keepAlive() } else engine.stop()
        render(turnOn)
    }
    private fun render(on: Boolean) {
        qsTile?.apply { state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() }
    }
}
