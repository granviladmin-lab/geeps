package app.geeps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import java.util.Locale

/** Foreground service that feeds Engine's position into the system's test location providers. */
class MockService : Service() {
    companion object {
        const val ACTION_STOP = "app.geeps.STOP"
        private const val CHANNEL = "geeps"
        private const val NOTIF_ID = 1
        private const val TICK_MS = 500L
    }

    private lateinit var lm: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private val providers = mutableListOf<String>()
    private var last = 0L
    private var ticks = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(LocationManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Spoofing status", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        try {
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(NOTIF_ID, notification())
        } catch (e: Exception) {
            fail("Couldn't start: ${e.message}"); return START_NOT_STICKY
        }
        if (!Engine.running) {
            if (!setupProviders()) {
                fail("GEEPS isn't the mock location app. Pick it in Developer options."); return START_NOT_STICKY
            }
            Engine.running = true
            Engine.start()
            last = SystemClock.elapsedRealtime()
            handler.post(loop)
        }
        return START_NOT_STICKY
    }

    private fun fail(msg: String) {
        Engine.error = msg
        Engine.running = false
        Engine.changed()
        stopSelf()
    }

    private val loop = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            Engine.tick((now - last) / 1000.0)
            last = now
            if (Engine.expired) { expiredNotice(); stopSelf(); return }
            push()
            if (++ticks % 4 == 0) updateNotification()
            Engine.changed()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        for (p in providers) {
            try { lm.setTestProviderEnabled(p, false) } catch (_: Exception) {}
            try { lm.removeTestProvider(p) } catch (_: Exception) {}
        }
        providers.clear()
        Engine.running = false
        Engine.joyX = 0f; Engine.joyY = 0f
        Engine.changed()
        super.onDestroy()
    }

    private fun setupProviders(): Boolean {
        val names = mutableListOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        if (Build.VERSION.SDK_INT >= 31) names += LocationManager.FUSED_PROVIDER
        for (p in names) {
            try {
                try { lm.removeTestProvider(p) } catch (_: Exception) {}
                val fine = p != LocationManager.NETWORK_PROVIDER
                if (Build.VERSION.SDK_INT >= 31) {
                    lm.addTestProvider(p, ProviderProperties.Builder()
                        .setHasAltitudeSupport(true).setHasSpeedSupport(true).setHasBearingSupport(true)
                        .setHasSatelliteRequirement(p == LocationManager.GPS_PROVIDER)
                        .setAccuracy(if (fine) ProviderProperties.ACCURACY_FINE else ProviderProperties.ACCURACY_COARSE)
                        .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
                        .build())
                } else {
                    @Suppress("DEPRECATION")
                    lm.addTestProvider(p, false, p == LocationManager.GPS_PROVIDER, false, false, true, true, true,
                        Criteria.POWER_LOW, if (fine) Criteria.ACCURACY_FINE else Criteria.ACCURACY_COARSE)
                }
                lm.setTestProviderEnabled(p, true)
                providers += p
            } catch (e: SecurityException) {
                if (p == LocationManager.GPS_PROVIDER) return false
            } catch (_: Exception) {
            }
        }
        return providers.isNotEmpty()
    }

    private fun push() {
        val pos = Engine.output()
        val acc = Engine.accuracy()
        for (p in providers) {
            val l = Location(p).apply {
                latitude = pos.lat
                longitude = pos.lng
                altitude = Engine.altitude
                accuracy = if (p == LocationManager.NETWORK_PROVIDER) acc * 4 else acc
                speed = Engine.curSpeed
                if (Engine.curSpeed > 0) bearing = Engine.bearing
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                verticalAccuracyMeters = acc * 1.5f
                speedAccuracyMetersPerSecond = 0.3f
                bearingAccuracyDegrees = 8f
            }
            try { lm.setTestProviderLocation(p, l) } catch (_: Exception) {}
        }
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, MockService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val text = String.format(Locale.US, "%.5f, %.5f", Engine.lat, Engine.lng) +
            when {
                Engine.mode == Engine.Mode.ROUTE -> " · " + Engine.routeStatus()
                Engine.expiryActive() -> " · expires in " + Engine.clock(Engine.expireLeft)
                Engine.curSpeed > 0 -> String.format(Locale.US, " · %.0f mph", Engine.curSpeed / 0.44704)
                else -> ""
            }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("GEEPS is spoofing your location")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    /** Leave a dismissible note that spoofing ended on its own. */
    private fun expiredNotice() {
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("GEEPS pin expired")
            .setContentText("Spoofing stopped after ${fmtExpiry(Engine.pinExpiry)}. Your real location is back.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification())
    }
}

/** "30 min", "1 h 15 min", "45s" */
fun fmtExpiry(sec: Int): String = when {
    sec <= 0 -> "never"
    sec >= 3600 && sec % 3600 == 0 -> "${sec / 3600} h"
    sec >= 3600 -> "${sec / 3600} h ${(sec % 3600) / 60} min"
    sec % 60 == 0 -> "${sec / 60} min"
    sec < 60 -> "${sec}s"
    else -> "${sec / 60}m ${sec % 60}s"
}
