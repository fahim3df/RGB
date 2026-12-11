package dev.ringglow

import android.content.pm.PackageManager
import android.os.Parcel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

private const val SERVICE = "miui.lights.ILightsManager"
private const val SET_CUSTOM_LIGHT = 4      // reverse-engineered transaction code
private const val CALLER = "com.android.camera"
private const val STYLE_CAMERA = 12

object Log {
    val lines = MutableStateFlow(listOf<String>())
    fun add(s: String) = lines.update { (listOf(s) + it).take(40) }
}

enum class Backend { Simulation, Shizuku, Root }

class LedHardwareController {
    @Volatile var backend = Backend.Simulation
    private var shell: Process? = null
    private var lastError = ""

    fun shizukuReady() = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Blocking; call off the main thread. */
    fun hasRoot() = runCatching { ProcessBuilder("su", "-c", "id").start().waitFor() == 0 }.getOrDefault(false)

    fun set(color: Int, ms: Int) {
        runCatching {
            when (backend) {
                Backend.Simulation -> Unit
                Backend.Shizuku -> binder(color, ms)
                Backend.Root -> root(color, ms)
            }
        }.onFailure {
            val message = "$backend failed: $it"
            if (message != lastError) Log.add(message)
            lastError = message
        }
    }

    private fun binder(color: Int, ms: Int) {
        val remote = ShizukuBinderWrapper(requireNotNull(SystemServiceHelper.getSystemService(SERVICE)) { "$SERVICE not found" })
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SERVICE)
            intArrayOf(color, 0, ms, 0, 0).forEach(data::writeInt) // color, flash, on, off, brightness mode
            data.writeString(CALLER)
            data.writeInt(STYLE_CAMERA)
            data.writeInt(0) // user id
            check(remote.transact(SET_CUSTOM_LIGHT, data, reply, 0)) { "transaction rejected" }
            reply.readException()
        } finally { data.recycle(); reply.recycle() }
    }

    // One long-lived su shell: spawning su per frame is far too slow.
    private fun root(color: Int, ms: Int) {
        val p = shell?.takeIf { it.isAlive }
            ?: ProcessBuilder("sh", "-c", "su >/dev/null 2>&1").start().also { shell = it }
        p.outputStream.write(("service call $SERVICE $SET_CUSTOM_LIGHT i32 $color i32 0 i32 $ms i32 0 i32 0 " +
            "s16 $CALLER i32 $STYLE_CAMERA i32 0\n").toByteArray())
        p.outputStream.flush()
    }
}
