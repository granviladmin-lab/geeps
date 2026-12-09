package app.geeps

import java.util.Random
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** A point; in a route, [dwell] is how long to stay there, in seconds. */
data class P(val lat: Double, val lng: Double, val dwell: Int = 0)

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
    var travel = true          // false = jump straight to the next waypoint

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

    // Pin expiry: stop spoofing after this many seconds in Pin mode. 0 = never.
    var pinExpiry = 0
    var expireLeft = 0.0
        private set
    var expired = false
        private set
    var error: String? = null

    private var seg = 0        // segment being driven: route[seg] -> route[next(seg)]
    private var segPos = 0.0
    var atStop = -1            // index of the waypoint we're waiting at, -1 while moving
        private set
    var dwellLeft = 0.0        // seconds left at atStop
        private set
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
    fun moveWaypoint(i: Int, p: P) { route[i] = route[i].copy(lat = p.lat, lng = p.lng); routeVersion++; changed() }
    fun removeWaypoint(i: Int) { route.removeAt(i); routeVersion++; changed() }
    fun setDwell(i: Int, seconds: Int) {
        val old = route[i].dwell
        route[i] = route[i].copy(dwell = seconds.coerceAtLeast(0))
        if (running && atStop == i) dwellLeft = (dwellLeft + seconds - old).coerceAtLeast(0.0)
        routeVersion++; changed()
    }
    fun setRoute(ps: List<P>) { route.clear(); route.addAll(ps); routeVersion++ }

    /** Next waypoint after i, or null at the end of a non-looping route. */
    fun next(i: Int): Int? = when {
        i + 1 < route.size -> i + 1
        loop && route.size >= 2 -> 0
        else -> null
    }

    fun routeLength(): Double {
        var d = 0.0
        for (i in 1 until route.size) d += dist(route[i - 1], route[i])
        if (loop && route.size >= 2) d += dist(route.last(), route.first())
        return d
    }

    fun totalDwell(): Int = route.sumOf { it.dwell }

    /** One pass (one lap if looping): stay times plus driving time. */
    fun routeDuration(): Double = totalDwell() + if (travel) routeLength() / speed else 0.0

    /** Called when spoofing begins. */
    fun setExpiry(seconds: Int) {
        pinExpiry = seconds.coerceAtLeast(0)
        if (running) expireLeft = pinExpiry.toDouble()   // restart the countdown from now
        changed()
    }

    fun expiryActive() = mode == Mode.PIN && pinExpiry > 0

    fun start() {
        expired = false
        expireLeft = pinExpiry.toDouble()
        finished = false
        curSpeed = 0f
        dx = 0.0; dy = 0.0
        if (mode == Mode.ROUTE && route.size >= 2) {
            seg = 0; segPos = 0.0
            lat = route[0].lat; lng = route[0].lng
            bearing = bearingDeg(route[0], route[1]).toFloat()
            arrive(0)
        }
    }

    fun tick(dt: Double) {
        curSpeed = 0f
        if (expiryActive() && !expired) {
            expireLeft -= dt
            if (expireLeft <= 0) { expireLeft = 0.0; expired = true }
        }
        when (mode) {
            Mode.ROUTE -> if (route.size >= 2 && !finished) advanceRoute(dt)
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

    private fun arrive(i: Int) {
        atStop = i; seg = i; segPos = 0.0
        lat = route[i].lat; lng = route[i].lng
        dwellLeft = route[i].dwell.toDouble()
    }

    private fun advanceRoute(dt: Double) {
        var t = dt
        var guard = 0
        while (t > 0 && !finished && guard++ < 1000) {
            if (atStop >= 0) {
                if (dwellLeft > t) { dwellLeft -= t; t = 0.0; break }
                t -= dwellLeft; dwellLeft = 0.0
                val nx = next(atStop)
                if (nx == null) { finished = true; break }
                if (!travel) {
                    arrive(nx)
                    if (route[nx].dwell == 0) t = 0.0   // nothing to wait for: one jump per tick
                    continue
                }
                seg = atStop; segPos = 0.0; atStop = -1
            } else {
                val nx = next(seg) ?: run { finished = true; return }
                val a = route[seg]; val b = route[nx]
                val left = dist(a, b) - segPos
                val d = speed * t
                if (d < left) { segPos += d; t = 0.0 }
                else { t -= left / speed; arrive(nx) }
            }
        }
        if (atStop >= 0) { curSpeed = 0f; return }
        val nx = next(seg) ?: return
        val a = route[seg]; val b = route[nx]
        val len = dist(a, b)
        val f = if (len > 0) (segPos / len).coerceIn(0.0, 1.0) else 1.0
        lat = a.lat + (b.lat - a.lat) * f
        lng = a.lng + (b.lng - a.lng) * f
        if (len > 0) bearing = bearingDeg(a, b).toFloat()
        curSpeed = speed.toFloat()
    }

    /** What the route is doing right now, for the panel and notification. */
    fun routeStatus(): String {
        val n = route.size
        return when {
            finished -> "Route finished at waypoint $n"
            atStop >= 0 && route[atStop].dwell > 0 -> "At waypoint ${atStop + 1} of $n · ${clock(dwellLeft)} left"
            atStop >= 0 -> "At waypoint ${atStop + 1} of $n"
            else -> {
                val nx = next(seg) ?: return ""
                val left = dist(route[seg], route[nx]) - segPos
                "Heading to waypoint ${nx + 1} · ${clock(left / speed)}"
            }
        }
    }

    fun clock(sec: Double): String {
        val t = kotlin.math.ceil(sec).toLong().coerceAtLeast(0)
        return if (t >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", t / 3600, (t % 3600) / 60, t % 60)
        else String.format(java.util.Locale.US, "%d:%02d", t / 60, t % 60)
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
