package com.echo.assistant.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Interactive HSV colour wheel allowing users to select any accent colour.
 */
@Composable
fun AccentColorWheel(
    selectedHex: String,
    onColorSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 188.dp
) {
    var currentPos by remember { mutableStateOf<Offset?>(null) }

    val hueStops = remember {
        listOf(
            Color.Red,
            Color.Yellow,
            Color.Green,
            Color.Cyan,
            Color.Blue,
            Color.Magenta,
            Color.Red
        )
    }

    fun pickAt(point: Offset, width: Float, height: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(cx, cy) - 10f
        val dx = point.x - cx
        val dy = point.y - cy
        val dist = hypot(dx, dy).coerceAtMost(radius)
        val angleRad = atan2(dy.toDouble(), dx.toDouble())
        val hue = (((angleRad * 180.0 / PI) + 360.0) % 360.0).toFloat()
        val sat = (dist / radius).coerceIn(0f, 1f)
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 0.96f))
        val hex = String.format("#%06X", 0xFFFFFF and argb)
        currentPos = Offset(
            cx + cos(angleRad).toFloat() * dist,
            cy + sin(angleRad).toFloat() * dist
        )
        onColorSelected(hex)
    }

    Canvas(
        modifier = modifier
            .size(size)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    pickAt(offset, this.size.width.toFloat(), this.size.height.toFloat())
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    pickAt(change.position, this.size.width.toFloat(), this.size.height.toFloat())
                }
            }
    ) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = minOf(center.x, center.y) - 10f

        drawCircle(
            brush = Brush.sweepGradient(hueStops, center),
            radius = radius,
            center = center
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White, Color.Transparent),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )

        val parsed = runCatching { Color(android.graphics.Color.parseColor(selectedHex)) }
            .getOrDefault(Color(0xFF7C3AED))

        val indicator = currentPos ?: run {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(
                android.graphics.Color.rgb(
                    (parsed.red * 255).toInt(),
                    (parsed.green * 255).toInt(),
                    (parsed.blue * 255).toInt()
                ),
                hsv
            )
            val rad = hsv[0] * PI / 180.0
            val r = hsv[1] * radius
            Offset(
                center.x + cos(rad).toFloat() * r,
                center.y + sin(rad).toFloat() * r
            )
        }

        drawCircle(color = parsed, radius = 12f, center = indicator)
        drawCircle(color = Color.White, radius = 12f, center = indicator, style = Stroke(width = 3.5f))
    }
}
