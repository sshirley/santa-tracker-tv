package tv.santatracker.app

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import tv.santatracker.core.Land
import tv.santatracker.core.Route
import tv.santatracker.core.SantaState
import tv.santatracker.core.wrapLng
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.tan

/** Mercator y in "degrees", so one unit matches one degree of longitude at the equator. */
private fun mercator(lat: Double): Double {
    val clamped = lat.coerceIn(-82.0, 82.0)
    return Math.toDegrees(ln(tan(PI / 4 + Math.toRadians(clamped) / 2)))
}

/** Land rings with latitudes already projected, so each frame only shifts and scales. */
private class ProjectedLand(land: Land) {
    val rings: List<FloatArray> = land.rings.map { ring ->
        FloatArray(ring.size).also { out ->
            for (i in ring.indices step 2) {
                out[i] = ring[i]
                out[i + 1] = mercator(ring[i + 1].toDouble()).toFloat()
            }
        }
    }
}

/**
 * A simple offline world map centred on [centerLat], [centerLng], [spanDegrees] wide.
 * When [flying] is set, draws Santa's trail, the stops he has visited, the next stop and Santa himself.
 */
@Composable
fun WorldMap(
    land: Land,
    route: Route,
    centerLat: Double,
    centerLng: Double,
    spanDegrees: Float,
    modifier: Modifier = Modifier,
    flying: SantaState.Flying? = null,
    landAlpha: Float = 1f,
) {
    val projected = remember(land) { ProjectedLand(land) }
    val labelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = Snow.toArgb()
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(6f, 0f, 0f, Night.toArgb())
        }
    }
    val santaPaint = remember { Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER } }

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val pxPerDeg = w / spanDegrees
        val cy = mercator(centerLat.coerceIn(-70.0, 75.0))
        fun x(lng: Double) = (w / 2 + (lng - centerLng) * pxPerDeg).toFloat()
        fun y(lat: Double) = (h / 2 - (mercator(lat) - cy) * pxPerDeg).toFloat()

        drawRect(Ocean)

        // Land, drawn at three 360-degree offsets so the map wraps around the date line.
        val landFill = LandColor.copy(alpha = landAlpha)
        val landStroke = LandEdge.copy(alpha = landAlpha)
        for (k in -1..1) {
            val shift = k * 360.0
            for (ring in projected.rings) {
                val path = Path()
                for (i in ring.indices step 2) {
                    val px = (w / 2 + (ring[i] + shift - centerLng) * pxPerDeg).toFloat()
                    val py = (h / 2 - (ring[i + 1] - cy) * pxPerDeg).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                drawPath(path, landFill)
                drawPath(path, landStroke, style = Stroke(width = 1.5f))
            }
        }

        if (flying == null) return@Canvas

        // Santa's trail: visited stops then his current position, unwrapped so it never jumps across the map.
        val stops = route.stops
        val trail = ArrayList<Pair<Double, Double>>(flying.previousIndex + 2)
        var lastLng = stops[0].lng
        for (i in 0..flying.previousIndex) {
            val s = stops[i]
            lastLng += wrapLng(s.lng - lastLng)
            trail += s.lat to lastLng
        }
        lastLng += wrapLng(flying.lng - lastLng)
        trail += flying.lat to lastLng
        val trailShift = flying.lng - lastLng // a multiple of 360

        val trailPath = Path()
        trail.forEachIndexed { i, (lat, lng) ->
            val px = x(lng + trailShift)
            val py = y(lat)
            if (i == 0) trailPath.moveTo(px, py) else trailPath.lineTo(px, py)
        }
        drawPath(trailPath, SantaRed.copy(alpha = 0.8f), style = Stroke(width = 4f, cap = StrokeCap.Round))

        // Visited stops as small gold dots (skip the North Pole start).
        for (i in 1 until trail.size - 1) {
            val (lat, lng) = trail[i]
            drawCircle(Gold, radius = 4f, center = Offset(x(lng + trailShift), y(lat)))
        }

        // Next stop: a ring and its name.
        val next = flying.next
        val nextLng = flying.lng + wrapLng(next.lng - flying.lng)
        val nextPos = Offset(x(nextLng), y(next.lat))
        if (!flying.atStop) {
            drawCircle(Snow, radius = 10f, center = nextPos, style = Stroke(width = 3f))
            labelPaint.textSize = 26f
            drawContext.canvas.nativeCanvas.drawText(next.city, nextPos.x + 16f, nextPos.y + 9f, labelPaint)
        }

        // Santa.
        val santa = Offset(x(flying.lng), y(flying.lat))
        drawCircle(Color(0x55E53935), radius = 34f, center = santa)
        drawCircle(SantaRed, radius = 22f, center = santa)
        drawCircle(Snow, radius = 22f, center = santa, style = Stroke(width = 3f))
        santaPaint.textSize = 30f
        drawContext.canvas.nativeCanvas.drawText("🎅", santa.x, santa.y + 11f, santaPaint)
    }
}
