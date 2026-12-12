package tv.santatracker.core

/**
 * A clock that can be moved and sped up for testing.
 * Debug time = anchorDebug + (real - anchorReal) * speed.
 */
class DebugClock(private val realNow: () -> Long = System::currentTimeMillis) {
    private var anchorReal = realNow()
    private var anchorDebug = anchorReal
    var speed: Double = 1.0
        private set

    val isReal: Boolean get() = speed == 1.0 && anchorDebug == anchorReal

    fun now(): Long = anchorDebug + ((realNow() - anchorReal) * speed).toLong()

    fun setTime(millis: Long) {
        anchorReal = realNow()
        anchorDebug = millis
    }

    fun shiftBy(millis: Long) = setTime(now() + millis)

    fun setSpeed(newSpeed: Double) {
        val current = now()
        anchorReal = realNow()
        anchorDebug = current
        speed = newSpeed
    }

    fun reset() {
        anchorReal = realNow()
        anchorDebug = anchorReal
        speed = 1.0
    }
}
