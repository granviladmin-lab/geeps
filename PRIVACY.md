# GEEPS Privacy Policy

**Effective 11 December 2026**

GEEPS ("the app", package `com.geeps.myapp`) is a GPS location emulator for Android. It lets you set a pretend location, or a route, that other apps on your phone will see. This policy explains what data the app uses and where it goes.

## Summary

- The developer collects **no data** from the app.
- No accounts, ads, analytics or crash reporting.
- Your real and emulated locations stay on your phone.
- The only things that leave your phone are map tile requests and the text of place searches (details below).

## Data we collect

None. GEEPS has no user accounts and no analytics, advertising or crash-reporting services. The developer does not receive, store or share any data from the app.

## Permissions and why they are used

| Permission | Why |
|---|---|
| Location (precise and approximate) | To show your real position on the map when you press the locate button, and to run the location emulation service. Foreground only: the app does not request background location. |
| Mock location (selected in Developer options) | To feed the location you choose to Android, so other apps see it. |
| Foreground service (location) | Keeps the emulation running while you use other apps, with a persistent notification so you can see it is on and stop it at any time. |
| Notifications | To show that notification. |
| Internet and network state | To download map tiles and look up places you search for. |

## Location

Your real location and the locations you emulate are used only on your device. They are never sent to the developer or to anyone else by the app. While emulation is on, other apps on your phone receive the emulated location from Android, as intended. Those apps' own privacy policies apply to what they do with it.

## Data stored on your device

Your pin, routes, waypoint stay times, favourites and settings are saved in the app's private storage on your phone. Nothing is backed up to a server by the app. Uninstalling the app or clearing its data deletes them.

## Third-party services

- **Map tiles** come from OpenStreetMap (tile.openstreetmap.org). As with any website, their servers receive your IP address and the map area being viewed. See the [OpenStreetMap Foundation privacy policy](https://osmfoundation.org/wiki/Privacy_Policy).
- **Place search**: text you type into the search box is sent to your phone's built-in Android geocoder (provided by your device maker or Google) or, as a fallback, to [OpenStreetMap Nominatim](https://nominatim.openstreetmap.org), to look up the place. Searches for plain coordinates stay on the device.

These requests use HTTPS.

## Children

The app is not directed at children under 13 and does not knowingly collect data from anyone.

## Changes

Changes to this policy will be posted here with a new effective date. The history of this file in this repository shows every past version.

## Contact

Questions or requests about this policy: open an issue at <https://github.com/granviladmin-lab/geeps/issues>.
