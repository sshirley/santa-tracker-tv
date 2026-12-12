package tv.santatracker.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TrackerTest {
    private val route = Route.parse(File("../app/src/main/assets/route.tsv").readText())
    private val tracker = Tracker(route)
    private val takeoff2026 = tracker.takeoffMillis(2026)

    @Test fun routeLoads() {
        assertTrue(route.stops.size > 400)
        assertEquals("takeoff", route.stops.first().id)
        assertEquals("landing", route.stops.last().id)
        assertEquals(25 * 3600L, route.flightSeconds)
    }

    @Test fun stopsAreInTimeOrder() {
        route.stops.zipWithNext().forEach { (a, b) ->
            assertTrue(a.arrive <= a.depart && a.depart <= b.arrive, "${a.id} -> ${b.id}")
        }
    }

    @Test fun countdownBeforeTakeoff() {
        val s = tracker.stateAt(takeoff2026 - 60_000)
        assertIs<SantaState.Countdown>(s)
        assertEquals(60_000, s.millisLeft)
    }

    @Test fun flyingBetweenStops() {
        val first = route.stops[1]
        val s = tracker.stateAt(takeoff2026 + first.arrive * 1000 - 30_000)
        assertIs<SantaState.Flying>(s)
        assertEquals(false, s.atStop)
        assertEquals(first.id, s.next.id)
        assertEquals(30_000, s.millisToNext)
    }

    @Test fun atStop() {
        val stop = route.stops[10]
        val s = tracker.stateAt(takeoff2026 + stop.arrive * 1000 + 1)
        assertIs<SantaState.Flying>(s)
        assertTrue(s.atStop)
        assertEquals(stop.id, s.previous.id)
        assertEquals(stop.presents, s.presents)
    }

    @Test fun crossesAntimeridianTheShortWay() {
        // Provideniya (-173) to Anadyr (177): midpoint should be near 180, not near 0.
        val a = route.stops[1]; val b = route.stops[2]
        val mid = takeoff2026 + (a.depart + b.arrive) * 500
        val s = tracker.stateAt(mid) as SantaState.Flying
        assertTrue(kotlin.math.abs(s.lng) > 170, "lng was ${s.lng}")
    }

    @Test fun landedThenNextYearCountdown() {
        assertIs<SantaState.Landed>(tracker.stateAt(takeoff2026 + route.flightSeconds * 1000 + 1))
        val dec30 = tracker.takeoffMillis(2026) + 6 * 86_400_000L
        val s = tracker.stateAt(dec30)
        assertIs<SantaState.Countdown>(s)
        assertEquals(tracker.takeoffMillis(2027), s.takeoffMillis)
    }

    @Test fun firstStopInTimeZone() {
        val london = tracker.firstStopNear(0)!!
        assertEquals(0, london.tzOffsetSeconds)
        assertTrue(tracker.firstStopNear(-7 * 3600)!!.tzOffsetSeconds <= 0)
    }

    @Test fun debugClockMovesAndSpeedsUp() {
        var real = 1_000L
        val clock = DebugClock { real }
        assertTrue(clock.isReal)
        clock.setTime(5_000)
        clock.setSpeed(60.0)
        real += 1_000
        assertEquals(65_000, clock.now())
        clock.reset()
        assertEquals(real, clock.now())
    }

    @Test fun formats() {
        assertEquals("1 day  00:00:01", formatCountdown(86_401_000))
        assertEquals("00:01:00", formatCountdown(60_000))
        assertEquals("1 h 05 min", formatShortDuration(3_900_000))
    }

    @Test fun kilkennyIsOnTheRoute() {
        val i = route.stops.indexOfFirst { it.id == "kilkenny" }
        assertTrue(i > 0, "Kilkenny missing")
        assertEquals("dublin", route.stops[i - 1].id)
        assertEquals("shannon", route.stops[i + 1].id)
        val presents = route.stops.map { it.presents }
        assertEquals(presents.sorted(), presents, "presents must never go down")
    }

    @Test fun landLoads() {
        val land = Land.parse(File("../app/src/main/assets/land.txt").readText())
        assertTrue(land.rings.size > 100)
    }
}
