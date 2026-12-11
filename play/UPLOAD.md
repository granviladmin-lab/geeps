# Uploading GEEPS to Google Play

Files:
- `../out/com.geeps.myapp.aab` (signed release bundle; rebuild with `./build.sh release`)
- `graphics/icon-512.png`, `graphics/feature-1024x500.png`
- `screenshots/` 1–5 (1080×2085, phone): pin + expiry, timed route, route running, schedule, dark map + joystick
- `listing.md` (copy-paste text), `privacy-policy.html` (must be hosted at a public URL)

Upload key: `../keys/upload.jks` + `keys/keystore.properties` (password inside). NOT in git.
BACK IT UP. If you lose it, Google support can reset the upload key, but it's a slow process.

## 1. Developer account
play.google.com/console → sign up ($25 one-time), identity verification.
Organization account (yours): no closed-test requirement, so you can go straight to Production. New *personal* accounts would have to run a **closed test with at least 12 testers for 14 days** before production access is unlocked.

## 2. Create app
Create app → name "GEEPS: GPS Location Emulator", App, Free. Accept declarations.

## 3. App content (Policy → App content)
- Privacy policy: https://granviladmin-lab.github.io/geeps-privacy/ (source: public repo granviladmin-lab/geeps-privacy; update both if the policy changes)
- Ads: No ads
- App access: All functionality available without special access.
  Instructions: "Enable Developer options, then select GEEPS under Select mock location app."
- Content rating: questionnaire → category Utility/Tools, answer No to everything → Everyone
- Target audience: 18+ (avoids Families policy)
- News app: No
- Data safety:
  - Collects or shares data: **No** (location is processed on the device only; nothing is sent to the developer)
  - Encrypted in transit: Yes (HTTPS for tiles and search)
- Government app: No. Financial features: None. Health: No.
- **Foreground service permission** declaration (FOREGROUND_SERVICE_LOCATION):
  - Task: "Location sharing / Navigation": the user starts location emulation, and the service keeps feeding the selected location to Android while other apps are open. The user can stop it from the persistent notification.
  - Video: short screen recording: Start Spoofing → open another maps app → notification → Stop. (Record with `adb shell screenrecord /sdcard/fgs.mp4`)
- Location permission: foreground only (no background location), so no extra declaration.

## 4. Store listing
Paste from listing.md, upload the icon, feature graphic and screenshots. Category: Tools.

## 5. Release
Testing → Closed testing → create track → Create release → upload com.geeps.myapp.aab
→ opt in to Play App Signing (default) → release notes "First release" → add tester emails → roll out.
After 14 days with at least 12 testers: Production → Create release (promote the same build).

## Updating later
Bump versionCode/versionName in app/build.gradle.kts → `./build.sh release` → upload the new AAB.
