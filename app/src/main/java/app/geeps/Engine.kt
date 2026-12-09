package app.geeps

import java.util.Random
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

data class P(val lat: Double, val lng: Double)

/**
 * The simulated position and how it moves. Lives in the app process and is
 * driven by MockService's tick loop on the main thread; the UI observes it.
 */
object Engine {
    enum class Mode { PIN, ROUTE }

    const val EARTH_R = 6_371_000.0

    var running = false
    var mode = Mode.PIN
    var lat = 35.4993          // Davidson, NC
    var lng = -80.8487
    var altitude = 240.0
    var speed = 1.34           // m/s, used by route and joystick
    var drift = true
    var loop = false

    val route = mutableListOf<P>()
    var routeVersion = 0
        private set

    // Joystick input, -1..1, y positive = north.
    var joyX = 0f
    var joyY = 0f

    // Last output state.
    var bearing = 0f
    var curSpeed = 0f
    var finished = false
    var error: String? = null

    private var seg = 0
    private var segPos = 0.0
    private var dx = 0.0      // drift offset in metres (east, north)
    private var dy = 0.0
    private val rnd = Random()

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) = listeners.add(l)
    fun unlisten(l: () -> Unit) = listeners.remove(l)
    fun changed() = listeners.forEach { it() }

    fun setPin(p: P) { lat = p.lat; lng = p.lng; changed() }

    fun addWaypoint(p: P) { route.add(p); routeVersion++; changed() }
    fun undoWaypoint() { if (route.isNotEmpty()) { route.removeAt(route.size - 1); routeVersion++; changed() } }
    fun clearRoute() { route.clear(); routeVersion++; changed() }
    fun setRoute(ps: List<P>) { route.clear(); route.addAll(ps); routeVersion++ }

    fun routeLength(): Double {
        var d = 0.0
        for (i in 1 until route.size) d += dist(route[i - 1], route[i])
        if (loop && route.size > 2) d += dist(route.last(), route.first())
        return d
    }

    /** Called when spoofing begins. */
    fun start() {
        finished = false
        curSpeed = 0f
        dx = 0.0; dy = 0.0
        if (mode == Mode.ROUTE && route.size >= 2) {
            seg = 0; segPos = 0.0
            lat = route[0].lat; lng = route[0].lng
            bearing = bearingDeg(route[0], route[1]).toFloat()
        }
    }

    fun tick(dt: Double) {
        curSpeed = 0f
        when (mode) {
            Mode.ROUTE -> if (route.size >= 2 && !finished) advanceRoute(speed * dt)
            Mode.PIN -> {
                val m = hypot(joyX, joyY).coerceAtMost(1f)
                if (m > 0.08f) {
                    val b = Math.toDegrees(atan2(joyX.toDouble(), joyY.toDouble()))
                    val moved = move(P(lat, lng), speed * m * dt, b)
                    lat = moved.lat; lng = moved.lng
                    bearing = ((b + 360) % 360).toFloat()
                    curSpeed = (speed * m).toFloat()
                }
            }
        }
        if (drift) {
            // Bounded random walk, a few metres, like a real receiver wandering.
            dx = (dx * 0.92 + rnd.nextGaussian() * 0.45).coerceIn(-4.0, 4.0)
            dy = (dy * 0.92 + rnd.nextGaussian() * 0.45).coerceIn(-4.0, 4.0)
        } else { dx = 0.0; dy = 0.0 }
    }

    /** Position to report, including drift. */
    fun output(): P {
        if (dx == 0.0 && dy == 0.0) return P(lat, lng)
        val dLat = Math.toDegrees(dy / EARTH_R)
        val dLng = Math.toDegrees(dx / (EARTH_R * cos(Math.toRadians(lat))))
        return P(lat + dLat, lng + dLng)
    }

    fun accuracy(): Float = if (drift) (3.0 + hypot(dx, dy) + rnd.nextDouble()).toFloat() else 3f

    private fun segCount() = if (loop && route.size > 2) route.size else route.size - 1

    private fun advanceRoute(d0: Double) {
        var d = d0
        var guard = 0
        while (d > 0 && guard++ < 10_000) {
            val a = route[seg]; val b = route[(seg + 1) % route.size]
            val left = dist(a, b) - segPos
            if (d < left) { segPos += d; d = 0.0 }
            else {
                d -= left; seg++; segPos = 0.0
                if (seg >= segCount()) {
                    if (loop && route.size > 2) seg = 0
                    else { seg = segCount() - 1; segPos = dist(route[seg], route[seg + 1]); finished = true; break }
                }
            }
        }
        val a = route[seg]; val b = route[(seg + 1) % route.size]
        val len = dist(a, b)
        val f = if (len > 0) (segPos / len).coerceIn(0.0, 1.0) else 1.0
        lat = a.lat + (b.lat - a.lat) * f
        lng = a.lng + (b.lng - a.lng) * f
        if (len > 0) bearing = bearingDeg(a, b).toFloat()
        curSpeed = if (finished) 0f else speed.toFloat()
    }

    fun dist(a: P, b: P): Double {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat)
        val dp = p2 - p1; val dl = Math.toRadians(b.lng - a.lng)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_R * atan2(sqrt(h), sqrt(1 - h))
    }

    fun bearingDeg(a: P, b: P): Double {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lng - a.lng)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    fun move(from: P, metres: Double, bearing: Double): P {
        val b = Math.toRadians(bearing)
        val dLat = metres * cos(b) / EARTH_R
        val dLng = metres * sin(b) / (EARTH_R * cos(Math.toRadians(from.lat)))
        return P(from.lat + Math.toDegrees(dLat), from.lng + Math.toDegrees(dLng))
    }
}
