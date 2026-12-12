package tv.santatracker.core

import java.time.LocalDate
import java.time.ZoneOffset

/** What Santa is doing at a given moment. */
sealed interface SantaState {
    /** Santa has not left yet. */
    data class Countdown(val takeoffMillis: Long, val millisLeft: Long) : SantaState

    /** Santa is out delivering presents. */
    data class Flying(
        val takeoffMillis: Long,
        val lat: Double,
        val lng: Double,
        /** The stop Santa is at, or the last one he left. */
        val previous: Stop,
        val previousIndex: Int,
        /** The stop Santa is at or heading to next. */
        val next: Stop,
        val atStop: Boolean,
        val presents: Long,
        val distanceKm: Double,
        /** Milliseconds until Santa arrives at [next] (0 while at a stop). */
        val millisToNext: Long,
    ) : SantaState

    /** Santa is back home; the next countdown starts soon. */
    data class Landed(val nextTakeoffMillis: Long, val presents: Long, val distanceKm: Double) : SantaState
}

/**
 * Turns a clock time into Santa's state. Takeoff is Dec 24 at 10:00 UTC every year,
 * the same schedule Google's Santa Tracker used.
 */
class Tracker(val route: Route) {

    fun takeoffMillis(year: Int): Long =
        LocalDate.of(year, 12, 24).atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** Santa shows as "home" until Dec 26 00:00 UTC, then the countdown to next year begins. */
    private fun homeUntilMillis(year: Int): Long =
        LocalDate.of(year, 12, 26).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

    fun stateAt(nowMillis: Long): SantaState {
        val year = java.time.Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).year
        val takeoff = takeoffMillis(year)
        val landing = takeoff + route.flightSeconds * 1000
        return when {
            nowMillis < takeoff -> SantaState.Countdown(takeoff, takeoff - nowMillis)
            nowMillis < landing -> flying(takeoff, nowMillis)
            nowMillis < homeUntilMillis(year) ->
                SantaState.Landed(takeoffMillis(year + 1), route.stops.last().presents, route.cumulativeKm.last())
            else -> takeoffMillis(year + 1).let { SantaState.Countdown(it, it - nowMillis) }
        }
    }

    private fun flying(takeoff: Long, nowMillis: Long): SantaState.Flying {
        val stops = route.stops
        val t = (nowMillis - takeoff) / 1000.0
        // Last stop Santa has reached.
        var i = 0
        while (i + 1 < stops.size && stops[i + 1].arrive <= t) i++
        val here = stops[i]
        if (t <= here.depart || i == stops.lastIndex) {
            return SantaState.Flying(
                takeoffMillis = takeoff, lat = here.lat, lng = here.lng,
                previous = here, previousIndex = i, next = stops[minOf(i + 1, stops.lastIndex)], atStop = true,
                presents = here.presents, distanceKm = route.cumulativeKm[i], millisToNext = 0,
            )
        }
        val next = stops[i + 1]
        val span = (next.arrive - here.depart).coerceAtLeast(1)
        val f = ((t - here.depart) / span).coerceIn(0.0, 1.0)
        // Interpolate across the shorter way round the globe.
        val dLng = wrapLng(next.lng - here.lng)
        val lng = wrapLng(here.lng + dLng * f)
        val lat = here.lat + (next.lat - here.lat) * f
        val presents = here.presents + ((next.presents - here.presents) * f).toLong()
        val km = route.cumulativeKm[i] + (route.cumulativeKm[i + 1] - route.cumulativeKm[i]) * f
        return SantaState.Flying(
            takeoffMillis = takeoff, lat = lat, lng = lng,
            previous = here, previousIndex = i, next = next, atStop = false,
            presents = presents, distanceKm = km,
            millisToNext = ((next.arrive - t) * 1000).toLong().coerceAtLeast(0),
        )
    }

    /**
     * The first stop in the viewer's time zone, used for "Santa reaches your area around ...".
     * Falls back to the stop whose offset is closest. Returns null only for an empty route.
     */
    fun firstStopNear(tzOffsetSeconds: Int): Stop? {
        val candidates = route.stops.drop(1).dropLast(1)
        return candidates.firstOrNull { it.tzOffsetSeconds == tzOffsetSeconds }
            ?: candidates.minByOrNull { kotlin.math.abs(it.tzOffsetSeconds - tzOffsetSeconds) }
    }
}
