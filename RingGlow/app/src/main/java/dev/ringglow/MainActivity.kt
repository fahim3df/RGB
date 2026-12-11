package dev.ringglow

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(darkColorScheme(background = Color.Black, surface = Color.Black)) { Surface(Modifier.fillMaxSize()) { Screen() } } }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Screen() {
        val e = engine
        val active by e.active.collectAsState()
        val argb by e.color.collectAsState()
        val log by Log.lines.collectAsState()
        val minutes by e.autoOffMinutes.collectAsState()
        var group by remember { mutableStateOf("Alert") }
        var brightness by remember { mutableFloatStateOf(e.brightness) }
        var speed by remember { mutableFloatStateOf(e.speed) }
        var backend by remember { mutableStateOf(e.led.backend) }
        val haptic = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        fun play(m: Mood) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); e.start(m); keepAlive() }

        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp)) {
            RingPreview(argb)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(active?.name ?: "Ring is off", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                Switch(active != null, { if (it) play(e.last()) else e.stop() })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Alert", "FX", "Ambient", "Gaming").forEach { FilterChip(group == it, { group = it }, { Text(it) }) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MOODS.filter { it.group == group }.forEach { m -> FilledTonalButton({ play(m) }) { Text(m.name) } }
            }
            Text("Brightness ${(brightness * 100).toInt()}%")
            Slider(brightness, { brightness = it; e.brightness = it }, valueRange = 0.1f..1f)
            Text("Speed %.1f×".format(speed))
            Slider(speed, { speed = it; e.speed = it }, valueRange = 0.5f..2f)
            Text("Auto-off (applies when a mode starts)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 15, 30, 60, 0).forEach { FilterChip(minutes == it, { e.autoOffMinutes.value = it }, { Text(if (it == 0) "Always on" else "$it min") }) }
            }

            Text("Connection: $backend", style = MaterialTheme.typography.titleMedium)
            Text("Turn on Back light effects in HyperOS settings before testing.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    runCatching {
                        if (e.led.shizukuReady()) { e.led.backend = Backend.Shizuku; backend = Backend.Shizuku }
                        else Shizuku.requestPermission(1)
                    }.onFailure { Log.add("Start the Shizuku app first: $it") }
                }) { Text("Use Shizuku") }
                OutlinedButton({
                    scope.launch {
                        if (withContext(Dispatchers.IO) { e.led.hasRoot() }) { e.led.backend = Backend.Root; backend = Backend.Root }
                        else Log.add("Root not available")
                    }
                }) { Text("Use root") }
                OutlinedButton({ open(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))) }) { Text("Autostart") }
                OutlinedButton({ open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) { Text("Battery limits") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Red" to 0xFF0000L, "Green" to 0x00FF00L, "Blue" to 0x0000FFL, "White" to 0xFFFFFFL).forEach { (name, c) ->
                    TextButton({ Log.add("Test $name via $backend"); play(Mood("Test $name", "Test", listOf(Step(c, 1000)))) }) { Text("Test $name") }
                }
            }
            log.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }

    private fun open(intent: Intent) { runCatching { startActivity(intent) }.onFailure { Log.add("Settings screen unavailable: $it") } }
}

/** Stylised dual-lens module. Both rings share one colour, like the Binder backend. */
@Composable
private fun RingPreview(argb: Int) {
    Canvas(Modifier.fillMaxWidth().height(260.dp)) {
        val r = size.height * 0.18f
        listOf(0.27f, 0.73f).forEach { y ->
            val c = Offset(size.width / 2, size.height * y)
            if (argb != 0) {
                val glow = Color(argb)
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.6f), Color.Transparent), c, r * 1.7f), r * 1.7f, c)
            }
            drawCircle(Color.Black, r * 1.08f, c)
            drawCircle(if (argb == 0) Color(0xFF262626) else Color(argb), r, c, style = Stroke(r * 0.12f))
            drawCircle(Color(0xFF141820), r * 0.72f, c)
            drawCircle(Color(0xFF05070B), r * 0.42f, c)
            drawCircle(Color.White.copy(alpha = 0.25f), r * 0.07f, c + Offset(-r * 0.18f, -r * 0.18f))
        }
    }
}
