package tv.santatracker.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.santatracker.core.DebugClock
import tv.santatracker.core.Land
import tv.santatracker.core.SantaState
import tv.santatracker.core.Tracker
import tv.santatracker.core.formatCount
import tv.santatracker.core.formatCountdown
import tv.santatracker.core.formatShortDuration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.TimeZone

private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dateFormat = DateTimeFormatter.ofPattern("EEEE d MMMM")

private fun localTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(timeFormat)

private fun localDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateFormat)

@Composable
fun SantaApp(tracker: Tracker, land: Land) {
    val clock = remember { DebugClock() }
    var now by remember { mutableLongStateOf(clock.now()) }
    var showDebug by remember { mutableStateOf(false) }
    var span by remember { mutableFloatStateOf(70f) }
    val context = LocalContext.current
    var use3d by remember { mutableStateOf(true) }
    // If the native 3D map was starting when the app last died, start on the 2D map this time.
    var globeStatus by remember {
        mutableStateOf<GlobeStatus>(
            if (nativeMapCrashedLastTime(context)) {
                clearNativeMapCrashFlag(context)
                GlobeStatus.Failed("the 3D map stopped the app last time; choose 3D view to try again")
            } else GlobeStatus.Loading
        )
    }
    // After a failure, choosing "3D view" again shows the 3D map even if the screen check fails.
    var forceGlobe by remember { mutableStateOf(false) }
    var zoom3d by remember { mutableFloatStateOf(7f) }

    LaunchedEffect(Unit) {
        while (true) {
            now = clock.now()
            delay(200)
        }
    }

    fun act(block: DebugClock.() -> Unit) {
        clock.block()
        now = clock.now()
    }

    val state = tracker.stateAt(now)

    BackHandler(enabled = showDebug) { showDebug = false }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Night)
                .onPreviewKeyEvent { event ->
                    // Up and down zoom the live map. Everything else is normal D-pad focus.
                    if (showDebug || state !is SantaState.Flying || event.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }
                    val globe = use3d && globeStatus !is GlobeStatus.Failed
                    when (event.key) {
                        Key.DirectionUp -> {
                            if (globe) zoom3d = (zoom3d + 0.5f).coerceAtMost(11f)
                            else span = (span / 1.5f).coerceAtLeast(12f)
                            true
                        }
                        Key.DirectionDown -> {
                            if (globe) zoom3d = (zoom3d - 0.5f).coerceAtLeast(3f)
                            else span = (span * 1.5f).coerceAtMost(360f)
                            true
                        }
                        else -> false
                    }
                },
        ) {
            when (state) {
                is SantaState.Countdown -> CountdownScreen(tracker, land, state)
                is SantaState.Flying -> TrackerScreen(
                    tracker, land, state, span,
                    use3d = use3d, globeStatus = globeStatus, zoom3d = zoom3d, verify3d = !forceGlobe,
                    onGlobeStatus = { globeStatus = it },
                )
                is SantaState.Landed -> LandedScreen(land, tracker, state)
            }

            // Top-right: shown while the test clock is not the real time.
            if (!clock.isReal) {
                Text(
                    "TEST TIME  ${localDate(now)} ${localTime(now)}  x${clock.speed.toInt()}",
                    color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(horizontal = SafeHorizontal, vertical = SafeVertical),
                )
            }

            // Bottom-right: test clock controls.
            Column(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(horizontal = SafeHorizontal, vertical = SafeVertical),
                horizontalAlignment = Alignment.End,
            ) {
                if (showDebug) {
                    DebugPanel(
                        onTakeoffSoon = { act { setTime(tracker.takeoffMillis(yearOf(now)) - 10_000) } },
                        onPlus10Min = { act { shiftBy(10 * 60_000L) } },
                        onPlusHour = { act { shiftBy(3_600_000L) } },
                        onBeforeLanding = {
                            act { setTime(tracker.takeoffMillis(yearOf(now)) + tracker.route.flightSeconds * 1000 - 60_000) }
                        },
                        onSpeed = { act { setSpeed(nextSpeed(speed)) } },
                        speed = clock.speed,
                        onReal = { act { reset() } },
                        onClose = { showDebug = false },
                    )
                } else {
                    val requester = remember { FocusRequester() }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state is SantaState.Flying) {
                            val failed3d = use3d && globeStatus is GlobeStatus.Failed
                            TvButton(
                                when {
                                    failed3d -> "Try 3D again"
                                    use3d -> "2D map"
                                    else -> "3D view"
                                },
                                onClick = {
                                    if (failed3d) {
                                        // Second try: show the 3D map whatever the screen check says.
                                        forceGlobe = true
                                        globeStatus = GlobeStatus.Loading
                                    } else {
                                        use3d = !use3d
                                        if (use3d) {
                                            forceGlobe = forceGlobe || globeStatus is GlobeStatus.Failed
                                            globeStatus = GlobeStatus.Loading
                                        }
                                    }
                                },
                            )
                        }
                        TvButton("Test clock", onClick = { showDebug = true }, modifier = Modifier.focusRequester(requester))
                    }
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        runCatching { requester.requestFocus() }
                    }
                }
            }
        }
    }
}

private fun yearOf(millis: Long): Int = Instant.ofEpochMilli(millis).atZone(java.time.ZoneOffset.UTC).year

private fun nextSpeed(speed: Double): Double = when {
    speed < 60 -> 60.0
    speed < 600 -> 600.0
    else -> 1.0
}

@Composable
private fun DebugPanel(
    onTakeoffSoon: () -> Unit,
    onPlus10Min: () -> Unit,
    onPlusHour: () -> Unit,
    onBeforeLanding: () -> Unit,
    onSpeed: () -> Unit,
    speed: Double,
    onReal: () -> Unit,
    onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Panel)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text("Test clock", color = Muted, fontSize = 18.sp)
        TvButton("Takeoff in 10 seconds", onTakeoffSoon, Modifier.focusRequester(first))
        TvButton("Skip ahead 10 minutes", onPlus10Min)
        TvButton("Skip ahead 1 hour", onPlusHour)
        TvButton("1 minute before landing", onBeforeLanding)
        TvButton("Speed x${speed.toInt()} (change)", onSpeed)
        TvButton("Back to real time", onReal)
        TvButton("Close", onClose)
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { first.requestFocus() }
    }
}

@Composable
private fun CountdownScreen(tracker: Tracker, land: Land, state: SantaState.Countdown) {
    Box(Modifier.fillMaxSize()) {
        WorldMap(
            land, tracker.route, centerLat = 20.0, centerLng = 10.0, spanDegrees = 360f,
            modifier = Modifier.fillMaxSize(), landAlpha = 0.35f,
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SafeHorizontal, vertical = SafeVertical),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Santa takes off in", color = Muted, fontSize = 36.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                formatCountdown(state.millisLeft),
                color = Snow, fontSize = 96.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(20.dp))
            Text(
                "Leaving the North Pole on ${localDate(state.takeoffMillis)} at ${localTime(state.takeoffMillis)}",
                color = Snow, fontSize = 28.sp, textAlign = TextAlign.Center,
            )
            yourArea(tracker, state.takeoffMillis)?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Gold, fontSize = 26.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

/** "Santa should reach your area around 23:40", from the first stop in the TV's time zone. */
private fun yourArea(tracker: Tracker, takeoffMillis: Long): String? {
    val offset = TimeZone.getDefault().getOffset(takeoffMillis) / 1000
    val stop = tracker.firstStopNear(offset) ?: return null
    return "Santa should reach your area around ${localTime(takeoffMillis + stop.arrive * 1000)}"
}

@Composable
private fun TrackerScreen(
    tracker: Tracker,
    land: Land,
    state: SantaState.Flying,
    span: Float,
    use3d: Boolean,
    globeStatus: GlobeStatus,
    zoom3d: Float,
    verify3d: Boolean,
    onGlobeStatus: (GlobeStatus) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        var globeDiag by remember { mutableStateOf("") }
        val showGlobe = use3d && globeStatus !is GlobeStatus.Failed
        if (showGlobe) {
            NativeGlobeView(state, zoom3d, verify3d, onGlobeStatus, { globeDiag = it }, Modifier.fillMaxSize())
            // If the map never draws, use the 2D map.
            val currentStatus by rememberUpdatedState(globeStatus)
            LaunchedEffect(Unit) {
                delay(60_000)
                if (currentStatus is GlobeStatus.Loading) onGlobeStatus(GlobeStatus.Failed("the 3D map did not start drawing"))
            }
        } else {
            WorldMap(
                land, tracker.route, centerLat = state.lat, centerLng = state.lng, spanDegrees = span,
                modifier = Modifier.fillMaxSize(), flying = state,
            )
        }

        // Top-left: title, hint and 3D status.
        Column(Modifier.padding(horizontal = SafeHorizontal, vertical = SafeVertical)) {
            Text("Santa is on his way!", color = Snow, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("Up / Down to zoom", color = Muted, fontSize = 18.sp)
            when {
                showGlobe && globeStatus is GlobeStatus.Loading ->
                    Text("Loading the 3D view...", color = Gold, fontSize = 18.sp)
                use3d && globeStatus is GlobeStatus.Failed ->
                    Text("3D view unavailable (${globeStatus.reason}), showing the 2D map", color = Gold, fontSize = 18.sp)
            }
            // Diagnostics while testing the 3D view: map engine, tiles, frames, screen check, errors.
            if (use3d && globeDiag.isNotEmpty()) {
                Text(globeDiag, color = Muted, fontSize = 14.sp, lineHeight = 17.sp)
            }
        }

        // Lower third: where Santa is and how much he has done.
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = SafeHorizontal, end = 260.dp, bottom = SafeVertical),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            InfoCard(Modifier.weight(1.4f)) {
                if (state.atStop) {
                    Label("Delivering presents in")
                    Big(state.previous.city)
                    Small(state.previous.region)
                    Small("Next stop: ${state.next.label}")
                } else {
                    Label("Flying to")
                    Big(state.next.city)
                    Small(state.next.region)
                    Small("Arrives in ${formatShortDuration(state.millisToNext)}")
                    Small("Last stop: ${state.previous.label}")
                }
            }
            InfoCard(Modifier.weight(1f)) {
                Label("Presents delivered")
                Big(formatCount(state.presents))
                Small("${formatCount(state.distanceKm.toLong())} km flown")
            }
        }
    }
}

@Composable
private fun LandedScreen(land: Land, tracker: Tracker, state: SantaState.Landed) {
    Box(Modifier.fillMaxSize()) {
        WorldMap(
            land, tracker.route, centerLat = 20.0, centerLng = 10.0, spanDegrees = 360f,
            modifier = Modifier.fillMaxSize(), landAlpha = 0.35f,
        )
        Column(
            Modifier.fillMaxSize().padding(horizontal = SafeHorizontal, vertical = SafeVertical),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Santa is back home at the North Pole", color = Snow, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Text(
                "${formatCount(state.presents)} presents delivered, ${formatCount(state.distanceKm.toLong())} km flown",
                color = Gold, fontSize = 30.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text("Merry Christmas!", color = Muted, fontSize = 28.sp)
        }
    }
}

@Composable
private fun InfoCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Panel)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) { content() }
}

@Composable private fun Label(text: String) = Text(text, color = Muted, fontSize = 20.sp)

@Composable private fun Big(text: String) =
    Text(
        text, color = Snow, fontSize = 40.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
    )

@Composable private fun Small(text: String) {
    if (text.isBlank()) return
    Text(text, color = Snow, fontSize = 20.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

