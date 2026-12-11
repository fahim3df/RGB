package dev.ringglow

import android.content.Context
import android.os.BatteryManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.random.Random

/** One keyframe. fade = blend from the previous colour during the hold. */
data class Step(val color: Long, val hold: Int, val gap: Int = 0, val fade: Boolean = false)
data class Mood(val name: String, val group: String, val steps: List<Step>, val random: String? = null)

private fun flash(c: Long, n: Int, on: Int = 70, pause: Int = 180) =
    List(n) { Step(c, on, if (it == n - 1) pause else 60) }
private fun waves(vararg c: Long, ms: Int = 1500) = c.map { Step(it, ms, fade = true) }
private const val RED = 0xFF0000L
private const val BLUE = 0x0030FFL

val MOODS = listOf(
    Mood("Police double", "Alert", flash(RED, 2) + flash(BLUE, 2)),
    Mood("Police single", "Alert", flash(RED, 1, 200) + flash(BLUE, 1, 200)),
    Mood("Pursuit", "Alert", flash(RED, 4, 45, 80) + flash(BLUE, 4, 45, 80)),
    Mood("Strobe", "FX", listOf(Step(0xFFFFFF, 50, 50))),
    Mood("Candle", "FX", listOf(Step(0xFF7A18, 90)), "candle"),
    Mood("Lightning", "FX", listOf(Step(0xCFE0FF, 50)), "storm"),
    Mood("Cyberpunk neon", "Ambient", waves(0xFF00C8, 0x00F0FF, ms = 900)),
    Mood("Sunset glow", "Ambient", waves(0xFF9500, 0xFF4F5E)),
    Mood("Ocean breeze", "Ambient", waves(0x00C2A8, 0x0038A8, ms = 2200)),
    Mood("Emerald forest", "Ambient", waves(0x00A651, 0x7BD65A, 0x00543C)),
    Mood("Aurora", "Ambient", waves(0x38FF9C, 0x23B5D3, 0x8A4FFF, ms = 2000)),
    Mood("Zen sleep", "Ambient", waves(0x602000, 0x080200, ms = 4000)),
    Mood("Gaming", "Gaming", waves(RED, 0x00FF00, BLUE, ms = 250)),
    Mood("Party", "Gaming", listOf(RED, 0xFFE600, 0x00FF66, BLUE, 0xFF00C8).map { Step(it, 120, 40) }),
)

class LightPatternEngine(private val context: Context, val led: LedHardwareController) {
    val active = MutableStateFlow<Mood?>(null)
    val color = MutableStateFlow(0) // ARGB mirrored by the on-screen preview
    @Volatile var brightness = 1f
    @Volatile var speed = 1f
    val autoOffMinutes = MutableStateFlow(15)
    private val prefs = context.getSharedPreferences("ring", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    init {
        scope.launch {
            active.collectLatest { mood ->
                if (mood == null) return@collectLatest
                try {
                    val limit = autoOffMinutes.value
                    if (limit == 0) run(mood) else withTimeoutOrNull(limit * 60_000L) { run(mood) }
                    active.compareAndSet(mood, null)
                } finally { emit(0, 50) } // always dark between modes
            }
        }
    }

    fun start(mood: Mood) { prefs.edit().putString("last", mood.name).apply(); active.value = mood }
    fun stop() { active.value = null }
    fun last() = MOODS.firstOrNull { it.name == prefs.getString("last", null) } ?: MOODS.first()

    private fun batteryLow() = context.getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) < 15

    private suspend fun run(mood: Mood) {
        var previous = mood.steps.last().color
        while (!batteryLow()) {
            for (s in mood.steps) {
                when (mood.random) {
                    "candle" -> show(s.color, Random.nextInt(50, 130), 0.35f + Random.nextFloat() * 0.65f)
                    "storm" -> {
                        repeat(Random.nextInt(1, 4)) { show(s.color, Random.nextInt(40, 90)); show(0, 60) }
                        delay((Random.nextLong(600, 3500) / speed).toLong())
                    }
                    else -> {
                        if (s.fade) {
                            val frames = (s.hold / speed / 50).toInt().coerceAtLeast(1)
                            for (i in 1..frames) { emit(scale(mix(previous, s.color, i / frames.toFloat()), brightness), 50); delay(50) }
                        } else show(s.color, s.hold)
                        if (s.gap > 0) show(0, s.gap)
                        previous = s.color
                    }
                }
            }
        }
    }

    private suspend fun show(c: Long, ms: Int, level: Float = 1f) {
        val d = (ms / speed).toInt().coerceAtLeast(40)
        emit(scale(c, brightness * level), d)
        delay(d.toLong())
    }

    private fun emit(argb: Int, ms: Int) { color.value = argb; led.set(argb, ms) }

    private fun mix(a: Long, b: Long, t: Float): Long = listOf(16, 8, 0).fold(0L) { out, shift ->
        val x = (a shr shift) and 0xFF
        val y = (b shr shift) and 0xFF
        out or ((x + ((y - x) * t).toLong()) shl shift)
    }

    private fun scale(c: Long, level: Float) = if (c == 0L) 0 else 0xFF000000.toInt() or mix(0, c, level).toInt()
}
