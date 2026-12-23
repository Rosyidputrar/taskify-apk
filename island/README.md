# Island Test

Kotlin test app for Xiaomi HyperOS Hyper Island (focus notifications):
timer, radio, and AI-agent progress notifications.

Payload structure reverse-engineered from Xiaomi Clock 17.45.0:
notification extras `miui.focus.param` (JSON), `miui.focus.actions`
(Bundle of Notification.Action), `miui.focus.pics` (Bundle of Icon),
`miui.showAction=true`.

## Layout
- `src/id/rosyid/islandtest/Focus.kt` — focus payload builder + canShowFocus check
- `src/id/rosyid/islandtest/IslandService.kt` — foreground service: timer, radio, agent
- `src/id/rosyid/islandtest/MainActivity.kt` — test UI + diagnostics
- `res/drawable/` — vector icons
- `AndroidManifest.xml`
- `build.sh` — manual build (aapt2 + kotlinc + d8 + zipalign + apksigner),
  expects Android SDK platform 35 + build-tools 35 and a Kotlin compiler;
  adjust paths at the top. No Gradle/AndroidX needed.

Package: `id.rosyid.islandtest`, minSdk 26, targetSdk 35.
Requires HyperOS 3+ device with Focus notifications / HyperIsland,
floating notifications, and show-in-status-bar allowed for the app.
