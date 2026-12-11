# GEEPS — GPS emulator for Android

Fakes the device's location system-wide through Android's mock location API (GPS, network and fused providers).

## Features
- **Pin**: tap the map (or drag the pin) to teleport. While running, taps teleport live.
- **Route**: tap waypoints, pick a speed (Walk 3 / Jog 6 / Bike 12 / Car 35 / Highway 65 mph or custom), optional Loop. Reports real speed and bearing.
- **Timed waypoints (v2)**: tap a waypoint to set how long to stay there (e.g. 1 for 5 min, 2 for 30 min, 3 for 25 min). GEEPS waits at each one, then drives to the next at the chosen speed, or jumps there instantly with **Jump between**. **Schedule** lists every stop with its stay and leg distance. While running, the panel and notification show a countdown ("At waypoint 2 of 3 · 24:13 left"). Long-press and drag a waypoint to move it.
- **Pin expiration (v2.1)**: the "Expires" chip in Pin mode stops spoofing after a set time (presets or any number of minutes; 0 = never). Countdown in the panel and notification; a notice says when it expired. Changing it while running restarts the countdown.
- **Joystick**: in Pin mode while running, walk or drive around with an on-screen stick (top speed = selected speed).
- **Natural drift**: a few metres of GPS wander plus varying accuracy, so the fix doesn't look frozen.
- **Search**: place names (Android Geocoder, OpenStreetMap Nominatim fallback) or `lat, lng`.
- **Favorites**: star button, or long-press the map. Long-press a favorite to delete it.
- Light or dark OpenStreetMap tiles (no API key). Foreground notification with a Stop action.

## Setup on the phone (one time)
1. Settings → About phone → tap **Build number** 7 times.
2. Settings → System → Developer options → **Select mock location app** → GEEPS.
3. Open GEEPS → Start. Grant location + notifications when asked (needed for the foreground service).

GEEPS shows these steps and a button to Developer options if it isn't selected yet.

Over USB you can skip step 2 with `adb shell appops set com.geeps.myapp android:mock_location allow`.

## Build
    ./build.sh            # → out/GEEPS.apk
    ./build.sh install    # build + adb install

Kotlin, AGP 9.4.1, minSdk 26, targetSdk 36, osmdroid 6.1.20. Sources are in `app/src/main/java/app/geeps/`:
`Engine.kt` (movement simulation), `MockService.kt` (test providers + 2 Hz feed), `MainActivity.kt` (UI), `JoystickView.kt`.

## Limits
- Apps can still tell a location is mocked: Android sets `isMock` on every fix, and banking or anti-cheat apps check it. That needs root, which this app doesn't use.
- The joystick is in-app only. It doesn't float over other apps.

## Privacy

GEEPS collects no data. See [PRIVACY.md](PRIVACY.md).
