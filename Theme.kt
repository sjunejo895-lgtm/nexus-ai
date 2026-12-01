package com.nexus.coach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palette: dark charcoal, red accent, neon cyan/green details. */
object NX {
    val Bg = Color(0xFF121317)
    val Card = Color(0xFF1C1E24)
    val Red = Color(0xFFE5233B)
    val Neon = Color(0xFF00E5FF)
    val Good = Color(0xFF39FF88)
    val Text = Color(0xFFEDEDF0)
    val Muted = Color(0xFF9AA0AA)
}

@Composable
fun NexusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = NX.Red, secondary = NX.Neon, background = NX.Bg, surface = NX.Card,
            onBackground = NX.Text, onSurface = NX.Text
        ),
        content = content
    )
}

@Composable
fun T(text: String, color: Color = NX.Text, size: Int = 15, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) {
    Text(text, color = color, fontSize = size.sp, fontWeight = weight, modifier = modifier, lineHeight = (size * 1.3f).sp)
}

@Composable
fun NCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(NX.Card)
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content
    )
}

@Composable
fun NButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick, modifier = modifier.heightIn(min = 54.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (primary) NX.Red else Color(0xFF2A2D36), contentColor = Color.White)
    ) { Text(text, fontWeight = FontWeight.Black, letterSpacing = 1.sp, fontSize = 14.sp) }
}

/** Page frame: back button + title. scroll=false is used by the touch exercises. */
@Composable
fun Screen(title: String, onBack: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val base = Modifier.fillMaxSize().background(NX.Bg).safeDrawingPadding()
    Column(
        (if (scroll) base.verticalScroll(rememberScrollState()) else base).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("< BACK", color = NX.Neon, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.weight(1f))
            Text(title, fontWeight = FontWeight.Black, color = NX.Text, fontSize = 18.sp, letterSpacing = 1.sp)
        }
        content()
    }
}

/** Circular progress ring. value < 0 means "no data". */
@Composable
fun Ring(value: Int, label: String, color: Color = NX.Neon) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(78.dp)) {
                val s = 8.dp.toPx()
                drawArc(Color(0xFF2A2D36), 0f, 360f, false, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), style = Stroke(s))
                if (value >= 0) drawArc(color, -90f, 360f * value / 100f, false, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), style = Stroke(s, cap = StrokeCap.Round))
            }
            Text(if (value < 0) "--" else "$value", color = NX.Text, fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
        Text(label, color = NX.Muted, fontSize = 12.sp)
    }
}

/** Small line chart for 0..100 values, oldest first. */
@Composable
fun Spark(values: List<Float>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(70.dp)) {
        drawLine(Color(0x33FFFFFF), Offset(0f, size.height), Offset(size.width, size.height), 2f)
        if (values.size < 2) return@Canvas
        val p = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = size.height * (1f - v.coerceIn(0f, 100f) / 100f)
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, NX.Neon, style = Stroke(4f, cap = StrokeCap.Round))
    }
}

@Composable
fun SevBar(sev: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 1..10) Box(Modifier.size(width = 14.dp, height = 6.dp).clip(RoundedCornerShape(3.dp)).background(if (i <= sev) NX.Red else Color(0xFF2A2D36)))
        T("  Severity $sev/10", NX.Muted, 12)
    }
}

@Composable
fun SettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T(label, modifier = Modifier.weight(1f))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = NX.Red))
    }
}

@Composable
fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, onChange: (Float) -> Unit) {
    Column {
        Row { T(label, modifier = Modifier.weight(1f)); T(shown, NX.Neon, 15, FontWeight.Bold) }
        Slider(value, onChange, valueRange = range, colors = SliderDefaults.colors(thumbColor = NX.Red, activeTrackColor = NX.Red))
    }
}

/**
 * A touch pad that reports raw touches that happen ON THIS PAD. (Android does not let an app read
 * touches made in another app, so Touch Analysis and the training exercises use this pad.)
 */
@Composable
fun TouchSurface(
    modifier: Modifier = Modifier,
    onDown: (Offset, Long, IntSize) -> Unit = { _, _, _ -> },
    onMove: (Offset, Long, IntSize) -> Unit = { _, _, _ -> },
    onUp: (Offset, Long, IntSize) -> Unit = { _, _, _ -> },
    draw: DrawScope.() -> Unit
) {
    val d = rememberUpdatedState(onDown)
    val m = rememberUpdatedState(onMove)
    val u = rememberUpdatedState(onUp)
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF181A20)).drawBehind(draw)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown()
                        d.value(down.position, down.uptimeMillis, size)
                        down.consume()
                        while (true) {
                            val c = awaitPointerEvent().changes.first()
                            if (c.pressed) { m.value(c.position, c.uptimeMillis, size); c.consume() }
                            else { u.value(c.position, c.uptimeMillis, size); c.consume(); break }
                        }
                    }
                }
            }
    )
}
