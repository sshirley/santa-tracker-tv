package tv.santatracker.app

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.maplibre.android.BuildConfig as MapLibreBuild
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.tile.TileOperation
import tv.santatracker.core.SantaState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import android.graphics.Color as AndroidColor

/** Where the 3D view is: still loading, running, or failed (then the 2D map is shown). */
sealed interface GlobeStatus {
    data object Loading : GlobeStatus
    data object Ready : GlobeStatus
    data class Failed(val reason: String) : GlobeStatus
}

private const val PREFS = "globe"
private const val KEY_STARTING = "native_map_starting"

/** The camera looks at the sleigh from this angle to its side, so it is seen flying across the screen. */
private const val SIDE_ANGLE = 60.0
private const val PITCH = 60.0

private const val SATELLITE =
    "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2020_3857/default/g/{z}/{y}/{x}.jpg"

private val STYLE_JSON = """
{
  "version": 8,
  "projection": { "type": "globe" },
  "sources": {
    "satellite": {
      "type": "raster", "tiles": ["$SATELLITE"], "tileSize": 256, "maxzoom": 14,
      "attribution": "Sentinel-2 cloudless 2020 by EOX IT Services GmbH (CC BY-NC-SA 4.0)"
    },
    "trail": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } },
    "visited": { "type": "geojson", "data": { "type": "FeatureCollection", "features": [] } }
  },
  "layers": [
    { "id": "space", "type": "background", "paint": { "background-color": "#04101f" } },
    { "id": "satellite", "type": "raster", "source": "satellite" },
    { "id": "trail", "type": "line", "source": "trail",
      "paint": { "line-color": "#ffd666", "line-width": 3, "line-opacity": 0.8 } },
    { "id": "visited", "type": "circle", "source": "visited",
      "paint": { "circle-color": "#ffd666", "circle-radius": 5, "circle-stroke-color": "#7a5c00", "circle-stroke-width": 1 } }
  ]
}
""".trimIndent()

/**
 * True if the native 3D map was starting when the app last stopped unexpectedly (for example a
 * crash in the TV's graphics driver). The flag is cleared once the map has drawn for a while.
 */
fun nativeMapCrashedLastTime(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_STARTING, false)

fun clearNativeMapCrashFlag(context: Context) =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_STARTING, false).apply()

private fun setStarting(context: Context, starting: Boolean) =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_STARTING, starting).commit()

/**
 * The 3D fly-over, drawn natively by MapLibre Native (globe build) on its own SurfaceView.
 * This skips the WebView, whose WebGL output the Vodafone box never put on screen.
 *
 * When the map has drawn its first frames, the app reads back what the SurfaceView actually
 * shows (PixelCopy). If it is empty, the status is Failed and the 2D map is shown. With
 * [verify] false (the person asked for 3D again after a failure), that check only reports.
 */
@Composable
fun NativeGlobeView(
    state: SantaState.Flying,
    zoom: Float,
    verify: Boolean,
    onStatus: (GlobeStatus) -> Unit,
    onDiagnostics: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    val diagCallback by rememberUpdatedState(onDiagnostics)
    val main = remember { Handler(Looper.getMainLooper()) }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var sleighX by remember { mutableFloatStateOf(-1000f) }
    var sleighY by remember { mutableFloatStateOf(-1000f) }
    var sleighRotation by remember { mutableFloatStateOf(0f) }
    var sleighFlip by remember { mutableStateOf(false) }
    var sleighScale by remember { mutableFloatStateOf(1f) }
    val heading = remember { doubleArrayOf(90.0) }
    val camBearing = remember { doubleArrayOf(Double.NaN) }
    val santa = remember { doubleArrayOf(state.lat, state.lng) }

    val diag = remember {
        object {
            var tilesOk = 0
            var tilesFailed = 0
            var frames = 0
            var screen = "not checked yet"
            var error = ""
            fun text() = "Native map (MapLibre ${MapLibreBuild.MAPLIBRE_VERSION_STRING}, globe)" +
                " | imagery $tilesOk ok/$tilesFailed failed | frames $frames\nscreen check: $screen" +
                (if (error.isNotEmpty()) "\n$error" else "")
        }
    }
    fun publish() = diagCallback(diag.text())

    fun placeSleigh() {
        val m = map ?: return
        val p = m.projection.toScreenLocation(LatLng(santa[0], santa[1]))
        sleighX = p.x
        sleighY = p.y
        // Screen angle of travel = heading - camera bearing (clockwise from up). The drawing faces right.
        var rot = wrap(heading[0] - m.cameraPosition.bearing) - 90.0
        val flip = abs(rot) > 90.0
        if (flip) rot = wrap(rot - 180.0)
        sleighRotation = rot.toFloat()
        sleighFlip = flip
        sleighScale = sleighScaleFor(m.cameraPosition.zoom)
    }

    val mapView = remember {
        MapLibre.getInstance(context)
        setStarting(context, true)
        val options = MapLibreMapOptions.createFromAttributes(context)
            .textureMode(false) // SurfaceView: goes straight to the screen compositor
            .logoEnabled(false)
            .attributionEnabled(false)
            .compassEnabled(false)
            .camera(
                CameraPosition.Builder().target(LatLng(state.lat, state.lng))
                    .zoom(zoom.toDouble()).tilt(PITCH).bearing(0.0).build()
            )
        MapView(context, options).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            onCreate(null)
            onStart()
            onResume()
            addOnDidFailLoadingMapListener { msg ->
                diag.error = "map failed: $msg"; publish()
                statusCallback(GlobeStatus.Failed("the 3D map failed to load ($msg)"))
            }
            addOnTileActionListener { op, _, _, _, _, _, sourceId ->
                if (sourceId == "satellite") {
                    if (op == TileOperation.EndParse) diag.tilesOk++
                    if (op == TileOperation.Error) diag.tilesFailed++
                }
            }
            addOnDidFinishRenderingFrameListener(MapView.OnDidFinishRenderingFrameListener { _, _, _ -> diag.frames++ })
            addOnCameraIsChangingListener { placeSleigh() }
            addOnCameraDidChangeListener { placeSleigh() }
            getMapAsync { m ->
                m.uiSettings.setAllGesturesEnabled(false)
                m.setMaxPitchPreference(70.0)
                m.setStyle(Style.Builder().fromJson(STYLE_JSON)) { s ->
                    style = s
                    map = m
                    placeSleigh()
                }
            }
        }
    }

    // Diagnostics once a second; the on-screen check a few seconds after the map is up.
    LaunchedEffect(mapView) {
        var checked = false
        var seconds = 0
        while (true) {
            kotlinx.coroutines.delay(1000)
            seconds++
            publish()
            if (!checked && map != null && diag.frames > 10 && seconds >= 6) {
                checked = true
                val surface = findSurfaceView(mapView)
                if (surface == null) {
                    diag.screen = "no surface found"
                    statusCallback(GlobeStatus.Ready)
                } else {
                    surfaceFraction(surface) { fraction ->
                        val pct = (fraction * 100).roundToInt()
                        when {
                            fraction < 0f -> { diag.screen = "could not read the screen"; statusCallback(GlobeStatus.Ready) }
                            fraction >= 0.05f || !verify -> { diag.screen = "$pct% of the map visible"; statusCallback(GlobeStatus.Ready) }
                            else -> {
                                diag.screen = "map not visible ($pct%)"
                                statusCallback(GlobeStatus.Failed("the TV did not display the native 3D map ($pct% visible)"))
                            }
                        }
                        publish()
                    }
                }
            }
            if (seconds == 20) setStarting(context, false) // it has run for a while without crashing
        }
    }

    DisposableEffect(mapView) {
        onDispose {
            main.removeCallbacksAndMessages(null)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Trail of visited stops.
    val visited = remember { ArrayList<DoubleArray>() }
    val visitedIds = remember { HashSet<String>() }

    // Follow Santa: ease the camera to him each tick, slowly swinging to look from his side.
    LaunchedEffect(state, zoom, map, style) {
        val m = map ?: return@LaunchedEffect
        val s = style ?: return@LaunchedEffect
        val next = state.next
        if (abs(next.lat - state.lat) + abs(next.lng - state.lng) > 0.0005) {
            heading[0] = bearing(state.lat, state.lng, next.lat, next.lng)
        }
        santa[0] = state.lat
        santa[1] = state.lng
        val want = wrap(heading[0] - SIDE_ANGLE)
        camBearing[0] = if (camBearing[0].isNaN()) want else wrap(camBearing[0] + wrap(want - camBearing[0]) * 0.15)
        m.easeCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(state.lat, state.lng))
                    .zoom(zoom.toDouble()).tilt(PITCH).bearing((camBearing[0] + 360.0) % 360.0).build()
            ),
            1000, false,
        )

        val prev = state.previous
        if (visitedIds.add(prev.id)) {
            visited.add(doubleArrayOf(prev.lat, prev.lng))
            if (visited.size > 400) visited.removeAt(0)
            val points = visited.joinToString(",") { String.format(Locale.US, "[%.5f,%.5f]", it[1], it[0]) }
            s.getSourceAs<GeoJsonSource>("visited")?.setGeoJson(
                """{"type":"Feature","properties":{},"geometry":{"type":"MultiPoint","coordinates":[$points]}}"""
            )
            if (visited.size >= 2) {
                s.getSourceAs<GeoJsonSource>("trail")?.setGeoJson(
                    """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[$points]}}"""
                )
            }
        }
        placeSleigh()
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.matchParentSize())
        if (map != null) {
            val density = LocalDensity.current
            val w = 240.dp
            val h = 96.dp
            val wPx = with(density) { w.toPx() }
            val hPx = with(density) { h.toPx() }
            Image(
                painter = painterResource(R.drawable.sleigh),
                contentDescription = "Santa's sleigh",
                modifier = Modifier
                    .offset { IntOffset((sleighX - wPx * 0.2f).roundToInt(), (sleighY - hPx * 0.75f).roundToInt()) }
                    .size(w, h)
                    .graphicsLayer {
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.2f, 0.75f)
                        rotationZ = sleighRotation
                        scaleX = if (sleighFlip) -sleighScale else sleighScale
                        scaleY = sleighScale
                    },
            )
        }
        // Imagery credit required by the CC BY-NC-SA licence.
        androidx.compose.material3.Text(
            "Imagery: Sentinel-2 cloudless 2020 by EOX (CC BY-NC-SA 4.0)",
            color = androidx.compose.ui.graphics.Color(0xB3FFFFFF),
            fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp),
            modifier = Modifier
                .align(androidx.compose.ui.Alignment.BottomEnd)
                .padding(end = SafeHorizontal, bottom = 8.dp),
        )
    }
}

/**
 * How big the sleigh is drawn at a camera zoom: full size at zoom 7 (the default), growing as the
 * camera zooms in and shrinking as it zooms out, but more gently than the map itself so it stays
 * visible from far away and doesn't fill the screen up close.
 */
internal fun sleighScaleFor(zoom: Double): Float =
    Math.pow(2.0, (zoom - 7.0) * 0.4).toFloat().coerceIn(0.3f, 2.5f)

private fun findSurfaceView(view: View): SurfaceView? {
    if (view is SurfaceView) return view
    if (view is ViewGroup) for (i in 0 until view.childCount) findSurfaceView(view.getChildAt(i))?.let { return it }
    return null
}

/**
 * Reads back what the SurfaceView shows on screen and reports the share of pixels that are not
 * the empty background (#04101f), or -1 if it cannot be read.
 */
private fun surfaceFraction(surface: SurfaceView, onResult: (Float) -> Unit) {
    if (surface.width == 0 || surface.height == 0) { onResult(-1f); return }
    val bitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(surface, bitmap, { result ->
            if (result != PixelCopy.SUCCESS) { onResult(-1f); return@request }
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            var lit = 0
            for (p in pixels) {
                val diff = abs(AndroidColor.red(p) - 4) + abs(AndroidColor.green(p) - 16) + abs(AndroidColor.blue(p) - 31)
                if (diff > 45) lit++
            }
            onResult(lit.toFloat() / pixels.size)
        }, Handler(Looper.getMainLooper()))
    } catch (e: IllegalArgumentException) {
        onResult(-1f)
    }
}

/** Wraps an angle to -180..180 degrees. */
private fun wrap(deg: Double): Double {
    var d = deg % 360.0
    if (d > 180.0) d -= 360.0
    if (d < -180.0) d += 360.0
    return d
}

/** Initial great-circle bearing from one point to another, degrees clockwise from north. */
private fun bearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dl = Math.toRadians(lng2 - lng1)
    val y = sin(dl) * cos(p2)
    val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
    return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
}
