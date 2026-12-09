package app.geeps

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var map: MapView
    private lateinit var pin: Marker
    private lateinit var routeLine: Polyline
    private val wpMarkers = mutableListOf<Marker>()
    private var drawnRouteKey = ""

    private lateinit var tabPin: TextView
    private lateinit var tabRoute: TextView
    private lateinit var status: TextView
    private lateinit var coords: TextView
    private lateinit var info: TextView
    private lateinit var routeRow: View
    private lateinit var btnLoop: TextView
    private lateinit var btnTravel: TextView
    private lateinit var btnExpire: TextView
    private lateinit var speeds: LinearLayout
    private lateinit var swDrift: Switch
    private lateinit var swJoy: Switch
    private lateinit var joystick: JoystickView
    private lateinit var btnGo: Button

    private var darkMap = false
    private var pendingStart = false
    private var pendingLocate = false
    private var wasRunning = false
    private lateinit var meDot: Marker

    // Preset speeds in mph.
    private val presets = listOf("Walk" to 3.0, "Jog" to 6.0, "Bike" to 12.0, "Car" to 35.0, "Highway" to 65.0)
    private val speedChips = mutableListOf<TextView>()
    private lateinit var customChip: TextView

    private val onEngine: () -> Unit = { runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = "GEEPS-Android/1.0"
        prefs = getSharedPreferences("geeps", MODE_PRIVATE)
        if (!Engine.running) loadState()

        setContentView(R.layout.activity_main)
        bindViews()
        setupMap()
        setupControls()
        applyInsets()
        applyMapStyle()
        if (resources.configuration.screenWidthDp > 600)
            findViewById<View>(R.id.bottom).layoutParams.width = dp(460)
        map.controller.setZoom(prefs.getFloat("zoom", 16f).toDouble())
        map.controller.setCenter(GeoPoint(Engine.lat, Engine.lng))
        map.addOnFirstLayoutListener { _, _, _, _, _ ->
            val gp = GeoPoint(Engine.lat, Engine.lng)
            map.controller.setCenter(gp)
            map.post { if (Engine.mode == Engine.Mode.ROUTE && Engine.route.size >= 2) fitRoute() else focus(gp, animate = false) }
        }
        refresh()
    }

    override fun onResume() { super.onResume(); map.onResume(); Engine.listen(onEngine); refresh(); locateMe(false) }
    override fun onPause() { super.onPause(); map.onPause(); Engine.unlisten(onEngine); saveState() }

    // ---------- setup ----------

    private fun bindViews() {
        map = findViewById(R.id.map)
        tabPin = findViewById(R.id.tabPin)
        tabRoute = findViewById(R.id.tabRoute)
        status = findViewById(R.id.status)
        coords = findViewById(R.id.coords)
        info = findViewById(R.id.info)
        routeRow = findViewById(R.id.routeRow)
        btnLoop = findViewById(R.id.btnLoop)
        btnTravel = findViewById(R.id.btnTravel)
        btnExpire = findViewById(R.id.btnExpire)
        speeds = findViewById(R.id.speeds)
        swDrift = findViewById(R.id.swDrift)
        swJoy = findViewById(R.id.swJoy)
        joystick = findViewById(R.id.joystick)
        btnGo = findViewById(R.id.btnGo)
    }

    private fun setupMap() {
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.isTilesScaledToDpi = true
        map.minZoomLevel = 3.0

        routeLine = Polyline(map).apply {
            outlinePaint.color = 0xFF2EE6A6.toInt()
            outlinePaint.strokeWidth = 6 * resources.displayMetrics.density
            outlinePaint.strokeCap = android.graphics.Paint.Cap.ROUND
            isGeodesic = false
            infoWindow = null
        }
        map.overlays.add(routeLine)

        pin = Marker(map).apply {
            icon = getDrawable(R.drawable.ic_pin)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            isDraggable = true
            infoWindow = null
            setOnMarkerClickListener { _, _ -> true }
            setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                override fun onMarkerDrag(m: Marker) {}
                override fun onMarkerDragStart(m: Marker) {}
                override fun onMarkerDragEnd(m: Marker) {
                    if (Engine.mode == Engine.Mode.PIN) Engine.setPin(P(m.position.latitude, m.position.longitude))
                    else refresh()
                }
            })
        }

        map.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                hideKeyboard()
                if (Engine.mode == Engine.Mode.PIN) Engine.setPin(P(p.latitude, p.longitude))
                else Engine.addWaypoint(P(p.latitude, p.longitude))
                return true
            }
            override fun longPressHelper(p: GeoPoint): Boolean {
                saveFavoriteDialog(P(p.latitude, p.longitude)); return true
            }
        }))
        meDot = Marker(map).apply {
            icon = getDrawable(R.drawable.me_dot)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            infoWindow = null
            setOnMarkerClickListener { _, _ -> true }
            setVisible(false)
        }
        map.overlays.add(meDot)
        map.overlays.add(pin)
    }

    private fun setupControls() {
        tabPin.setOnClickListener { setMode(Engine.Mode.PIN) }
        tabRoute.setOnClickListener { setMode(Engine.Mode.ROUTE) }
        findViewById<View>(R.id.btnUndo).setOnClickListener {
            if (Engine.running) toast("Stop spoofing to remove waypoints") else Engine.undoWaypoint()
        }
        findViewById<View>(R.id.btnClear).setOnClickListener {
            if (Engine.running) toast("Stop spoofing to clear the route")
            else if (Engine.route.isNotEmpty()) AlertDialog.Builder(this).setMessage("Clear all ${Engine.route.size} waypoints?")
                .setPositiveButton("Clear") { _, _ -> Engine.clearRoute() }.setNegativeButton("Cancel", null).show()
        }
        btnLoop.setOnClickListener { Engine.loop = !Engine.loop; Engine.changed() }
        btnTravel.setOnClickListener { Engine.travel = !Engine.travel; Engine.changed() }
        btnExpire.setOnClickListener { expiryDialog() }
        findViewById<View>(R.id.btnSchedule).setOnClickListener { scheduleDialog() }

        presets.forEach { (name, mph) ->
            val chip = chip("$name ${mph.toInt()}")
            chip.tag = mph
            chip.setOnClickListener { Engine.speed = mph * MPH; refresh() }
            speedChips += chip
            speeds.addView(chip)
        }
        customChip = chip("Custom")
        customChip.setOnClickListener { customSpeedDialog() }
        speeds.addView(customChip)

        swDrift.isChecked = Engine.drift
        swDrift.setOnCheckedChangeListener { _, on -> Engine.drift = on; refresh() }
        swJoy.isChecked = prefs.getBoolean("joy", false)
        swJoy.setOnCheckedChangeListener { _, _ -> refresh() }
        joystick.onMove = { x, y -> Engine.joyX = x; Engine.joyY = y }

        btnGo.setOnClickListener { if (Engine.running) stopSpoof() else startSpoof() }

        val search = findViewById<EditText>(R.id.search)
        search.setOnEditorActionListener { v, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { doSearch(v.text.toString()); true } else false
        }
        findViewById<ImageButton>(R.id.btnSearch).setOnClickListener { doSearch(search.text.toString()) }
        findViewById<ImageButton>(R.id.btnFav).setOnClickListener { favoritesDialog() }
        findViewById<ImageButton>(R.id.btnCenter).setOnClickListener { locateMe(true) }
        findViewById<ImageButton>(R.id.btnLayer).setOnClickListener {
            darkMap = !darkMap; applyMapStyle(); prefs.edit().putBoolean("dark", darkMap).apply()
        }
    }

    private fun chip(text: String) = TextView(this, null, 0, R.style.Chip).apply {
        this.text = text
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginEnd = dp(8) }
    }

    private fun applyInsets() {
        val overlay = findViewById<FrameLayout>(R.id.overlay)
        overlay.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
    }

    private fun applyMapStyle() {
        darkMap = prefs.getBoolean("dark", darkMap)
        map.overlayManager.tilesOverlay.setColorFilter(if (darkMap) DARK_TILES else null)
        map.overlayManager.tilesOverlay.loadingBackgroundColor = if (darkMap) 0xFF0E1116.toInt() else 0xFFE8E4DC.toInt()
        window.insetsController?.setSystemBarsAppearance(
            if (darkMap) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        map.invalidate()
    }

    // ---------- state ----------

    private fun setMode(m: Engine.Mode) {
        if (Engine.running) { toast("Stop spoofing to switch modes"); return }
        Engine.mode = m; Engine.changed()
        if (m == Engine.Mode.ROUTE && Engine.route.size >= 2) map.post { fitRoute() }
    }

    private fun refresh() {
        val running = Engine.running
        val routeMode = Engine.mode == Engine.Mode.ROUTE

        Engine.error?.let { msg -> Engine.error = null; mockSetupDialog(msg) }

        tabPin.isSelected = !routeMode
        tabRoute.isSelected = routeMode
        tabPin.isEnabled = !running || !routeMode
        tabRoute.isEnabled = !running || routeMode

        status.text = if (running) "● LIVE" else "○ IDLE"
        status.setTextColor(getColor(if (running) R.color.accent else R.color.muted))
        coords.text = String.format(Locale.US, "%.6f, %.6f", Engine.lat, Engine.lng)

        info.text = when {
            routeMode -> {
                val n = Engine.route.size
                when {
                    running -> Engine.routeStatus()
                    n < 2 -> "Tap the map to add waypoints ($n so far)"
                    else -> {
                        val stays = Engine.totalDwell()
                        val stayTxt = if (stays > 0) " · stays ${fmtDwell(stays)}" else " · tap a waypoint to set a stay time"
                        val move = if (Engine.travel) "${fmtDist(Engine.routeLength())} at ${fmtSpeed(Engine.speed)}" else "jumping"
                        "$n waypoints · $move$stayTxt · total ${fmtTime(Engine.routeDuration())}" +
                            if (Engine.loop) " per lap" else ""
                    }
                }
            }
            running && swJoy.isChecked -> "Drag the joystick to walk · ${fmtSpeed(Engine.speed)} max"
            running && Engine.pinExpiry > 0 -> "Pin expires in ${Engine.clock(Engine.expireLeft)} · then your real location returns"
            running -> "Tap or drag the pin to teleport"
            else -> "Tap the map to drop the pin · long-press to save a favorite"
        }

        routeRow.visibility = if (routeMode) View.VISIBLE else View.GONE
        btnLoop.isSelected = Engine.loop
        btnExpire.visibility = if (routeMode) View.GONE else View.VISIBLE
        btnExpire.isSelected = Engine.pinExpiry > 0
        btnExpire.text = when {
            Engine.pinExpiry == 0 -> "Expires: never"
            running -> "Expires in ${Engine.clock(Engine.expireLeft)}"
            else -> "Expires after ${fmtExpiry(Engine.pinExpiry)}"
        }
        btnTravel.text = if (Engine.travel) "Drive between" else "Jump between"
        swJoy.visibility = if (routeMode) View.INVISIBLE else View.VISIBLE
        val showJoy = running && !routeMode && swJoy.isChecked
        joystick.visibility = if (showJoy) View.VISIBLE else View.GONE
        if (!showJoy) { Engine.joyX = 0f; Engine.joyY = 0f }

        var matched = false
        speedChips.forEach { c ->
            val on = kotlin.math.abs((c.tag as Double) * MPH - Engine.speed) < 0.01
            c.isSelected = on; matched = matched || on
        }
        customChip.isSelected = !matched
        customChip.text = if (matched) "Custom" else "Custom ${fmtSpeed(Engine.speed)}"

        btnGo.text = if (running) "STOP" else "START SPOOFING"
        btnGo.setBackgroundResource(if (running) R.drawable.btn_stop else R.drawable.btn_go)

        // Map overlays
        val here = GeoPoint(Engine.lat, Engine.lng)
        if (running) meDot.setVisible(false)
        if (wasRunning && !running) map.postDelayed({ locateMe(false) }, 1500)
        if (wasRunning && !running && Engine.expired) toast("Pin expired · real location restored")
        wasRunning = running
        pin.position = here
        pin.setVisible(!routeMode || running || Engine.route.isEmpty())
        pin.isDraggable = !routeMode
        val key = "${Engine.routeVersion}/${Engine.mode}/${Engine.loop}/${if (running) Engine.atStop else -2}/${Engine.finished}"
        if (key != drawnRouteKey) { drawnRouteKey = key; drawRoute() }
        if (running && Engine.curSpeed > 0 && !inVisibleArea(here)) focus(here)
        map.invalidate()
    }

    private fun routeDrawPoints(): List<GeoPoint> {
        val pts = Engine.route.map { GeoPoint(it.lat, it.lng) }.toMutableList()
        if (Engine.loop && pts.size >= 2) pts += pts.first()
        return if (Engine.mode == Engine.Mode.ROUTE) pts else emptyList()
    }

    private fun drawRoute() {
        routeLine.setPoints(routeDrawPoints())
        wpMarkers.forEach { map.overlays.remove(it) }
        wpMarkers.clear()
        if (Engine.mode == Engine.Mode.ROUTE) {
            Engine.route.forEachIndexed { i, p ->
                val current = Engine.running && Engine.atStop == i
                val (icon, anchorV) = wpIcon(i + 1, p.dwell, current)
                val m = Marker(map).apply {
                    position = GeoPoint(p.lat, p.lng)
                    this.icon = icon
                    setAnchor(Marker.ANCHOR_CENTER, anchorV)
                    infoWindow = null
                    isDraggable = true
                    setOnMarkerClickListener { _, _ -> waypointDialog(i); true }
                    setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                        override fun onMarkerDrag(m: Marker) {}
                        override fun onMarkerDragStart(m: Marker) {}
                        override fun onMarkerDragEnd(m: Marker) {
                            if (i < Engine.route.size) Engine.moveWaypoint(i, P(m.position.latitude, m.position.longitude))
                        }
                    })
                }
                wpMarkers += m
                map.overlays.add(map.overlays.indexOf(pin), m)
            }
        }
    }

    private fun loadState() {
        Engine.lat = prefs.getString("lat", null)?.toDoubleOrNull() ?: Engine.lat
        Engine.lng = prefs.getString("lng", null)?.toDoubleOrNull() ?: Engine.lng
        Engine.speed = prefs.getFloat("speed", Engine.speed.toFloat()).toDouble()
        Engine.drift = prefs.getBoolean("drift", true)
        Engine.loop = prefs.getBoolean("loop", false)
        Engine.mode = if (prefs.getString("mode", "PIN") == "ROUTE") Engine.Mode.ROUTE else Engine.Mode.PIN
        val r = prefs.getString("route", "") ?: ""
        Engine.travel = prefs.getBoolean("travel", true)
        Engine.pinExpiry = prefs.getInt("expiry", 0)
        Engine.setRoute(r.split(";").mapNotNull { s ->
            val ab = s.split(",")
            if (ab.size >= 2) P(ab[0].toDouble(), ab[1].toDouble(), ab.getOrNull(2)?.toIntOrNull() ?: 0) else null
        })
    }

    private fun saveState() {
        prefs.edit()
            .putString("lat", Engine.lat.toString()).putString("lng", Engine.lng.toString())
            .putFloat("speed", Engine.speed.toFloat())
            .putBoolean("drift", Engine.drift).putBoolean("loop", Engine.loop)
            .putBoolean("joy", swJoy.isChecked)
            .putString("mode", Engine.mode.name)
            .putBoolean("travel", Engine.travel)
            .putInt("expiry", Engine.pinExpiry)
            .putString("route", Engine.route.joinToString(";") { "${it.lat},${it.lng},${it.dwell}" })
            .putFloat("zoom", map.zoomLevelDouble.toFloat())
            .apply()
    }

    // ---------- start / stop ----------

    private fun startSpoof() {
        if (Engine.mode == Engine.Mode.ROUTE && Engine.route.size < 2) { toast("Add at least 2 waypoints"); return }
        if (!mockAllowed()) { mockSetupDialog(null); return }
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.ACCESS_FINE_LOCATION
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isNotEmpty()) { pendingStart = true; requestPermissions(need.toTypedArray(), 1); return }
        saveState()
        startForegroundService(Intent(this, MockService::class.java))
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (pendingLocate) {
            pendingLocate = false
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) locateMe(true)
            else toast("Location permission is needed to find you")
            return
        }
        if (!pendingStart) return
        pendingStart = false
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startSpoof()
        else toast("GEEPS needs location permission to run in the background")
    }

    /**
     * Idle: find the real location, show the blue dot, and (if [move]) snap the pin and map there.
     * Spoofing: just center on the spoofed pin.
     */
    private fun locateMe(move: Boolean) {
        if (Engine.running) { if (move) focus(GeoPoint(Engine.lat, Engine.lng)); return }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (move) { pendingLocate = true; requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 2) }
            return
        }
        val lm = getSystemService(LocationManager::class.java)
        val names = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 31) names += LocationManager.FUSED_PROVIDER
        names += LocationManager.GPS_PROVIDER
        names += LocationManager.NETWORK_PROVIDER
        val providers = names.filter { try { lm.isProviderEnabled(it) } catch (_: Exception) { false } }
        if (providers.isEmpty()) { if (move) toast("Turn on Location in quick settings"); return }

        // Instant answer from a recent real (non-mock) fix, then refine with a fresh one.
        val recent = providers.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }
            .filter { !isMock(it) && android.os.SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 120_000_000_000L }
            .maxByOrNull { it.elapsedRealtimeNanos }
        if (recent != null) showReal(recent, move)
        else if (move) toast("Finding your location…")

        var moveOnFix = move && recent == null
        val onFix: (android.location.Location?) -> Unit = { loc ->
            if (loc != null && !isMock(loc) && !Engine.running) { showReal(loc, moveOnFix); moveOnFix = false }
            else if (loc == null && recent == null && move) toast("Couldn't get a GPS fix")
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(providers[0], null, mainExecutor) { onFix(it) }
            else @Suppress("DEPRECATION") lm.requestSingleUpdate(providers[0], { onFix(it) }, mainLooper)
        } catch (_: Exception) {}
    }

    private fun isMock(l: android.location.Location) =
        if (Build.VERSION.SDK_INT >= 31) l.isMock else @Suppress("DEPRECATION") l.isFromMockProvider

    private fun showReal(l: android.location.Location, move: Boolean) {
        val gp = GeoPoint(l.latitude, l.longitude)
        meDot.position = gp
        meDot.setVisible(true)
        if (move) {
            if (Engine.mode == Engine.Mode.PIN) Engine.setPin(P(l.latitude, l.longitude))
            focus(gp, maxOf(map.zoomLevelDouble, 17.0))
        }
        map.invalidate()
    }

    private fun stopSpoof() = stopService(Intent(this, MockService::class.java))

    private fun mockAllowed(): Boolean {
        val ops = getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), packageName)
        else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun mockSetupDialog(err: String?) {
        AlertDialog.Builder(this)
            .setTitle("One-time setup")
            .setMessage((err?.let { "$it\n\n" } ?: "") +
                "Android only lets the selected mock location app change your GPS.\n\n" +
                "1. Settings → About phone → tap Build number 7 times\n" +
                "2. Settings → System → Developer options\n" +
                "3. Select mock location app → GEEPS\n\n" +
                "Then come back and press Start.")
            .setPositiveButton("Open Developer options") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
            }
            .setNegativeButton("Later", null)
            .show()
    }

    // ---------- search ----------

    private fun doSearch(q0: String) {
        val q = q0.trim()
        if (q.isEmpty()) return
        hideKeyboard()
        parseCoords(q)?.let { goTo(it); return }
        toast("Searching…")
        Thread {
            val hit = try { geocode(q) } catch (_: Exception) { null }
            runOnUiThread { if (hit == null) toast("Nothing found for \"$q\"") else goTo(hit) }
        }.start()
    }

    private fun parseCoords(s: String): P? {
        val m = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*[, ]\s*(-?\d+(?:\.\d+)?)\s*$""").find(s) ?: return null
        val lat = m.groupValues[1].toDouble(); val lng = m.groupValues[2].toDouble()
        return if (lat in -90.0..90.0 && lng in -180.0..180.0) P(lat, lng) else null
    }

    private fun geocode(q: String): P? {
        if (Geocoder.isPresent()) {
            try {
                @Suppress("DEPRECATION")
                val r = Geocoder(this, Locale.getDefault()).getFromLocationName(q, 1)
                if (!r.isNullOrEmpty()) return P(r[0].latitude, r[0].longitude)
            } catch (_: Exception) {}
        }
        // Fallback: OpenStreetMap Nominatim.
        val url = URL("https://nominatim.openstreetmap.org/search?format=json&limit=1&q=" + URLEncoder.encode(q, "UTF-8"))
        val c = url.openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "GEEPS-Android/1.0")
        c.connectTimeout = 8000; c.readTimeout = 8000
        val body = c.inputStream.bufferedReader().use { it.readText() }
        val arr = JSONArray(body)
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return P(o.getString("lat").toDouble(), o.getString("lon").toDouble())
    }

    private fun goTo(p: P) {
        focus(GeoPoint(p.lat, p.lng), maxOf(map.zoomLevelDouble, 15.0))
        if (Engine.mode == Engine.Mode.PIN) Engine.setPin(p)
    }

    // ---------- favorites ----------

    private fun favorites(): JSONArray = JSONArray(prefs.getString("favs", "[]"))

    private fun favoritesDialog() {
        val favs = favorites()
        val names = mutableListOf("★  Save current pin…")
        for (i in 0 until favs.length()) names += favs.getJSONObject(i).getString("name")
        val dlg = AlertDialog.Builder(this)
            .setTitle(if (favs.length() == 0) "Favorites" else "Favorites · long-press to delete")
            .setItems(names.toTypedArray()) { _, which ->
                if (which == 0) saveFavoriteDialog(P(Engine.lat, Engine.lng))
                else favs.getJSONObject(which - 1).let { goTo(P(it.getDouble("lat"), it.getDouble("lng"))) }
            }
            .setNegativeButton("Close", null)
            .show()
        dlg.listView.setOnItemLongClickListener { _, _, pos, _ ->
            if (pos == 0) return@setOnItemLongClickListener false
            val name = names[pos]
            AlertDialog.Builder(this).setMessage("Delete \"$name\"?")
                .setPositiveButton("Delete") { _, _ ->
                    favs.remove(pos - 1)
                    prefs.edit().putString("favs", favs.toString()).apply()
                    dlg.dismiss(); favoritesDialog()
                }
                .setNegativeButton("Cancel", null).show()
            true
        }
    }

    private fun saveFavoriteDialog(p: P) {
        val input = EditText(this).apply {
            hint = "Name"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
        }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Save favorite")
            .setMessage(String.format(Locale.US, "%.6f, %.6f", p.lat, p.lng))
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { String.format(Locale.US, "%.4f, %.4f", p.lat, p.lng) }
                val favs = favorites().put(JSONObject().put("name", name).put("lat", p.lat).put("lng", p.lng))
                prefs.edit().putString("favs", favs.toString()).apply()
                toast("Saved \"$name\"")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun customSpeedDialog() {
        val input = EditText(this).apply {
            hint = "mph"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.1f", Engine.speed / MPH)); selectAll()
        }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle("Custom speed (mph)")
            .setView(box)
            .setPositiveButton("Set") { _, _ ->
                val v = input.text.toString().toDoubleOrNull()
                if (v != null && v > 0 && v <= 500) { Engine.speed = v * MPH; refresh() } else toast("Enter 0–500 mph")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- timed waypoints ----------

    /** Numbered waypoint dot with its stay time underneath. Returns the drawable and its vertical anchor. */
    private fun wpIcon(n: Int, dwell: Int, current: Boolean): Pair<android.graphics.drawable.Drawable, Float> {
        val d = resources.displayMetrics.density
        val accent = getColor(R.color.accent)
        val txt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 12 * d; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val label = if (dwell > 0) fmtDwell(dwell) else null
        val r = 13 * d
        val labelW = label?.let { txt.measureText(it) + 14 * d } ?: 0f
        val w = maxOf(2 * r + 6 * d, labelW).toInt() + 2
        val h = (2 * r + 6 * d + if (label != null) 22 * d else 0f).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val cx = w / 2f; val cy = r + 3 * d
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fill.color = if (current) accent else 0xFFFFFFFF.toInt()
        c.drawCircle(cx, cy, r, fill)
        fill.style = android.graphics.Paint.Style.STROKE; fill.strokeWidth = 3 * d; fill.color = accent
        c.drawCircle(cx, cy, r, fill)
        txt.color = 0xFF0E1116.toInt()
        c.drawText("$n", cx, cy - (txt.ascent() + txt.descent()) / 2, txt)
        if (label != null) {
            val top = 2 * r + 8 * d
            val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xF0151A21.toInt() }
            c.drawRoundRect(cx - labelW / 2, top, cx + labelW / 2, top + 19 * d, 9 * d, 9 * d, bg)
            txt.color = accent
            c.drawText(label, cx, top + 9.5f * d - (txt.ascent() + txt.descent()) / 2, txt)
        }
        return android.graphics.drawable.BitmapDrawable(resources, bmp) to (cy / h)
    }

    private fun waypointDialog(i: Int) {
        if (i >= Engine.route.size) return
        val p = Engine.route[i]
        val input = EditText(this).apply {
            hint = "Minutes to stay (0 = pass through)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            if (p.dwell > 0) setText(fmtNum(p.dwell / 60.0))
            setSelectAllOnFocus(true)
        }
        val presetsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(0, 5, 10, 15, 30, 45, 60, 120).forEach { m ->
            presetsRow.addView(chip(if (m == 0) "None" else if (m < 60) "$m min" else "${m / 60} h").apply {
                setOnClickListener { input.setText(if (m == 0) "0" else "$m"); input.setSelection(input.text.length) }
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), 0)
            addView(TextView(this@MainActivity).apply {
                text = String.format(Locale.US, "%.6f, %.6f", p.lat, p.lng)
                setTextColor(getColor(R.color.muted)); typeface = android.graphics.Typeface.MONOSPACE
            })
            addView(input)
            addView(android.widget.HorizontalScrollView(this@MainActivity).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dp(8), 0, 0)
                addView(presetsRow)
            })
        }
        val b = AlertDialog.Builder(this)
            .setTitle("Waypoint ${i + 1} · stay time")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val min = input.text.toString().trim().ifEmpty { "0" }.toDoubleOrNull()
                if (min == null || min < 0 || min > 24 * 60) toast("Enter 0 to 1440 minutes")
                else Engine.setDwell(i, kotlin.math.round(min * 60).toInt())
            }
            .setNegativeButton("Cancel", null)
        if (!Engine.running) b.setNeutralButton("Delete") { _, _ -> Engine.removeWaypoint(i) }
        b.show()
    }

    private fun expiryDialog() {
        val input = EditText(this).apply {
            hint = "Minutes (0 = no expiration)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(fmtNum(Engine.pinExpiry / 60.0))
            setSelectAllOnFocus(true)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(0, 5, 15, 30, 60, 120, 240).forEach { m ->
            row.addView(chip(if (m == 0) "Never" else if (m < 60) "$m min" else "${m / 60} h").apply {
                setOnClickListener { input.setText("$m"); input.setSelection(input.text.length) }
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), 0)
            addView(TextView(this@MainActivity).apply {
                text = if (Engine.running) "Changing it restarts the countdown from now."
                       else "When it runs out, spoofing stops and your real location comes back."
                setTextColor(getColor(R.color.muted))
            })
            addView(input)
            addView(android.widget.HorizontalScrollView(this@MainActivity).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(0, dp(8), 0, 0)
                addView(row)
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Pin expiration")
            .setView(box)
            .setPositiveButton("Set") { _, _ ->
                val min = input.text.toString().trim().ifEmpty { "0" }.toDoubleOrNull()
                if (min == null || min < 0 || min > 7 * 24 * 60) toast("Enter 0 to 10080 minutes")
                else Engine.setExpiry(kotlin.math.round(min * 60).toInt())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun scheduleDialog() {
        val r = Engine.route
        if (r.isEmpty()) { toast("Tap the map to add waypoints first"); return }
        val rows = r.mapIndexed { i, p ->
            val stay = if (p.dwell > 0) "stay ${fmtDwell(p.dwell)}" else "pass through"
            val nx = Engine.next(i)
            val leg = when {
                nx == null -> "end"
                Engine.travel -> "then ${fmtDist(Engine.dist(p, r[nx]))} to ${nx + 1}"
                else -> "then jump to ${nx + 1}"
            }
            val now = if (Engine.running && Engine.atStop == i) "▶ " else ""
            "$now${i + 1}.  $stay · $leg"
        }
        AlertDialog.Builder(this)
            .setTitle("Schedule · ${fmtTime(Engine.routeDuration())}${if (Engine.loop) " per lap" else ""}")
            .setItems(rows.toTypedArray()) { _, which -> waypointDialog(which) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun fmtDwell(sec: Int): String = when {
        sec >= 3600 && sec % 3600 == 0 -> "${sec / 3600} h"
        sec >= 3600 -> "${sec / 3600} h ${(sec % 3600) / 60} min"
        sec % 60 == 0 -> "${sec / 60} min"
        sec < 60 -> "${sec}s"
        else -> "${sec / 60}m ${sec % 60}s"
    }

    private fun fmtNum(v: Double) = if (v == kotlin.math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.2f", v).trimEnd('0')

    // ---------- map framing ----------

    /** Screen band (y from, y to) not covered by the search bar or the bottom panel. */
    private fun visibleBand(): Pair<Int, Int> {
        val loc = IntArray(2)
        findViewById<View>(R.id.btnFav).getLocationInWindow(loc)
        val top = loc[1] + findViewById<View>(R.id.btnFav).height
        val bottomView = if (joystick.visibility == View.VISIBLE) joystick else findViewById<View>(R.id.panel)
        bottomView.getLocationInWindow(loc)
        val mapLoc = IntArray(2).also { map.getLocationInWindow(it) }
        val bottom = loc[1]
        return (top - mapLoc[1]) to (bottom - mapLoc[1]).coerceAtLeast(top - mapLoc[1] + 1)
    }

    private fun inVisibleArea(gp: GeoPoint): Boolean {
        val pt = map.projection.toPixels(gp, null)
        val (top, bottom) = visibleBand()
        return pt.x in 0..map.width && pt.y in top..bottom
    }

    /** Center [gp] in the visible band instead of the middle of the (partly covered) map. */
    private fun focus(gp: GeoPoint, zoom: Double? = null, animate: Boolean = true) {
        if (map.width == 0) { map.controller.setCenter(gp); return }
        if (zoom != null && zoom != map.zoomLevelDouble) map.controller.setZoom(zoom)
        map.controller.setCenter(map.mapCenter)   // refresh projection at the new zoom
        val (top, bottom) = visibleBand()
        val dy = map.height / 2 - (top + bottom) / 2
        val proj = map.projection
        val pt = proj.toPixels(gp, null)
        val c = proj.fromPixels(pt.x, pt.y + dy) as GeoPoint
        if (animate) map.controller.animateTo(c) else map.controller.setCenter(c)
    }

    /** Zoom and pan so every waypoint is inside the visible band. */
    private fun fitRoute() {
        val r = Engine.route
        if (r.size < 2 || map.width == 0) return
        val n = r.maxOf { it.lat }; val sLat = r.minOf { it.lat }
        val e = r.maxOf { it.lng }; val w = r.minOf { it.lng }
        val center = GeoPoint((n + sLat) / 2, (e + w) / 2)
        map.controller.setCenter(center)
        val (top, bottom) = visibleBand()
        val proj = map.projection
        val a = proj.toPixels(GeoPoint(n, w), null); val b = proj.toPixels(GeoPoint(sLat, e), null)
        val boxW = maxOf(1, kotlin.math.abs(b.x - a.x)); val boxH = maxOf(1, kotlin.math.abs(b.y - a.y))
        val fit = minOf(map.width * 0.8 / boxW, (bottom - top) * 0.75 / boxH)
        val z = kotlin.math.floor(map.zoomLevelDouble + kotlin.math.ln(fit) / kotlin.math.ln(2.0)).coerceIn(3.0, 19.0)
        focus(center, z, animate = false)
    }

    // ---------- helpers ----------

    private fun fmtSpeed(ms: Double): String {
        val mph = ms / MPH
        return if (mph < 10) String.format(Locale.US, "%.1f mph", mph) else String.format(Locale.US, "%.0f mph", mph)
    }

    private fun fmtDist(m: Double): String {
        val mi = m / 1609.344
        return if (mi < 0.1) String.format(Locale.US, "%.0f ft", m * 3.28084) else String.format(Locale.US, "%.2f mi", mi)
    }

    private fun fmtTime(s: Double): String {
        val t = s.toLong()
        return when {
            t < 60 -> "${t}s"
            t < 3600 -> "${t / 60} min"
            else -> "${t / 3600} h ${(t % 3600) / 60} min"
        }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken, 0)
        currentFocus?.clearFocus()
    }

    companion object {
        const val MPH = 0.44704
        // Inverted, slightly desaturated and cooled tiles for a night map.
        private val DARK_TILES = android.graphics.ColorMatrixColorFilter(floatArrayOf(
            -0.85f, -0.10f, -0.05f, 0f, 235f,
            -0.10f, -0.80f, -0.05f, 0f, 240f,
            -0.10f, -0.10f, -0.70f, 0f, 245f,
            0f, 0f, 0f, 1f, 0f))
    }
}
