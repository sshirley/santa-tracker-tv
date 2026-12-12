package tv.santatracker.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One stop on Santa's route. Times are seconds after takeoff. */
data class Stop(
    val id: String,
    val city: String,
    val region: String,
    val lat: Double,
    val lng: Double,
    val arrive: Long,
    val depart: Long,
    val presents: Long,
    val tzOffsetSeconds: Int,
) {
    val label: String get() = if (region.isBlank() || region == city) city else "$city, $region"
}

/** Santa's whole route, in order, from takeoff at the North Pole to landing back home. */
class Route(val stops: List<Stop>) {
    init {
        require(stops.size >= 2) { "A route needs at least two stops" }
    }

    /** Seconds from takeoff to landing. */
    val flightSeconds: Long get() = stops.last().arrive

    /** Kilometres flown when Santa reaches each stop. */
    val cumulativeKm: DoubleArray = DoubleArray(stops.size).also { km ->
        for (i in 1 until stops.size) {
            km[i] = km[i - 1] + distanceKm(stops[i - 1].lat, stops[i - 1].lng, stops[i].lat, stops[i].lng)
        }
    }

    companion object {
        /** Parses the tab-separated route file shipped in the app's assets. */
        fun parse(text: String): Route = Route(
            text.lineSequence()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line ->
                    val f = line.split('\t')
                    require(f.size >= 9) { "Bad route line: $line" }
                    Stop(
                        id = f[0], city = f[1], region = f[2],
                        lat = f[3].toDouble(), lng = f[4].toDouble(),
                        arrive = f[5].toLong(), depart = f[6].toLong(),
                        presents = f[7].toLong(), tzOffsetSeconds = f[8].toInt(),
                    )
                }
                .toList()
        )
    }
}

/** Great-circle distance in kilometres. */
fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLng = Math.toRadians(lng2 - lng1)
    val a = sin(dLat / 2).let { it * it } +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).let { it * it }
    return 2 * r * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

/** Wraps a longitude into [-180, 180). */
fun wrapLng(lng: Double): Double = ((lng + 540.0) % 360.0) - 180.0
