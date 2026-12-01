# NEXUS AI – Live Gaming Coach (Android, v0.1.0)

## Status, read this first

The source is complete, but **it has not been compiled yet.** This environment has no Android SDK and no internet access, so no APK was produced here. Build it in Android Studio using the steps below. If the build reports errors, send the first few error lines and they can be fixed quickly.

The app measures how your **view moves** from the screen. It does not find enemies, your crosshair, cover, or the HUD, and it never sends input to the game. Those features need a trained vision model that this version does not include. The app says so on its screens rather than guessing.

## Requirements

- Android Studio Ladybug (2024.2.1) or newer, because the project uses AGP 8.7 and Kotlin 2.0.21
- JDK 17 (Android Studio includes one)
- Android SDK Platform 35 (Android Studio installs it on first sync)
- Phone: Moto G35 5G on Android 15 (targetSdk 35; minSdk is 26)

## Build the APK

1. Unzip the package (it creates a `NexusAI` folder). In Android Studio choose **File > Open** and select the `NexusAI` folder.
2. Let Gradle sync. The Gradle wrapper jar is not included in this package. If Android Studio does not create it, open a terminal in `NexusAI` and run `gradle wrapper --gradle-version 8.9` (this needs a local Gradle install).
3. Choose **Build > Build App Bundle(s) / APK(s) > Build APK(s)**. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Install on the Moto G35 (Android 15)

- **Option A, from Android Studio:** Settings > About phone > tap *Build number* seven times. Then Settings > System > Developer options > turn on *USB debugging*. Connect the phone and press Run.
- **Option B, sideload the APK:** copy `app-debug.apk` to the phone, open it from the Files app, and allow installs from that app when asked. If Play Protect warns, choose *Install anyway*. The app is not on the Play Store.

## First run

1. Open **NEXUS AI** and tap **START LIVE COACH**.
2. Grant **Display over other apps** when prompted. This shows the floating bubble.
3. Allow notifications (Android 13 and later).
4. Tap **START LIVE COACH** again and choose **Start now** on Android's screen-capture prompt. Android shows this prompt each time analysis starts.
5. Switch to your game within 8 seconds. Analysis begins after the warm-up.
6. Tap the red **N** bubble to open the coach panel. **✕** stops capture immediately. You can also stop from the notification or the app.

## Permissions and why

| Permission | Why |
|---|---|
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Keeps screen analysis running while you play. Android requires a visible notification. |
| `SYSTEM_ALERT_WINDOW` | The floating coach bubble and panel. |
| `POST_NOTIFICATIONS` | The notification with the STOP button. |
| *(no INTERNET permission)* | The app physically cannot upload frames, sessions, or anything else. |

Screen frames are shrunk to 320x180, reduced to an 80x45 grayscale grid, measured, and discarded. Nothing is written to disk except your session summaries, training results, and sensitivity profiles, which stay in the app's local database.

## Extra

`extras/headshot-range.html` is a separate browser mini-game. It is not part of the Android app.

## Build without Android Studio

Push this folder to a GitHub repository. The workflow in `.github/workflows/build-apk.yml` builds the debug APK; download it from the Actions tab (artifact `NexusAI-debug-apk`).

## Project layout

```
app/src/main/java/com/nexus/coach/
  MainActivity.kt            Screen routing; accepts "route" extras from the overlay
  analysis/Geometry.kt       hyp(): Float vector length (kotlin.math.hypot is Double-only)
  analysis/MotionAnalyzer.kt View-movement analysis: block matching, swings, overshoot/undershoot, jerk
  analysis/Engines.kt        Advice text (EN/HI/UR), mistake rules, HUD checker, sensitivity advisor
  data/Store.kt              SQLite (sessions, training, profiles) and SharedPreferences settings
  service/CaptureService.kt  MediaProjection foreground service and floating overlay
  service/Voice.kt           Text-to-Speech coach with cooldowns; shared live state
  ui/Theme.kt                Dark theme, reusable components, touch pad
  ui/ScreensA.kt             Dashboard, live control, aim analysis, mistakes, history, report, settings
  ui/ScreensB.kt             Touch analysis, HUD analyzer, sensitivity advisor, training mode
```

## Features

**Implemented**
- Live screen analysis with start, pause, resume, and stop, plus a visible notification
- Adjustable analysis interval (100–500 ms), battery-saver mode (never faster than 300 ms)
- Floating draggable bubble with an expandable panel, transparency and size controls, pause, mute, and shortcuts to Sensitivity and HUD
- Aim analysis from view movement: large swings, overshoots, short drags, direction changes, speed, jerkiness, and a view-movement score (estimate)
- Mistake report with title, observation, why it matters, fix, practice exercise, and severity for each finding (view movement, training results, and HUD)
- HUD analyzer: entered positions and sizes, recommended starting layout drawn on a diagram, size, reach, and spacing checks, current vs recommended comparison, save and clear
- Sensitivity advisor: six settings (General, Red Dot, 2x, 4x, Sniper, Free Look), current values, playstyle, gameplay data, and test feedback. Outputs include recommendations, a reason for each change, confidence, test steps, multiple profiles, apply, and restore previous
- Touch analysis on its own pad: drag length, direction, duration, path efficiency, consistency score, and touch-area heatmap
- Training: drag precision, reaction (five rounds, early taps rejected), and tracking (15 seconds), with progress charts over time
- Voice coach with on/off, volume, frequency, cooldowns, and English, Hindi, or Roman Urdu selection
- Dashboard with status, view score history, HUD efficiency, touch consistency, sensitivity profile, recent mistakes, and session counts
- Session history and a session report with aim analysis, mistakes, HUD and touch status, improvement since the last session, sensitivity suggestions, and a next training plan
- Local storage only; sessions can be deleted

**Partly implemented**
- Aim consistency and mistake history: shown as measurements, not as separate dashboard scores
- Control familiarity, movement, and positioning practice: self-logged only, labelled as not measured
- Roman Urdu speech: uses the English (India) voice, because Android has no Roman Urdu voice
- Hindi speech: needs a Hindi voice installed in the phone's text-to-speech settings

**Not implemented (and why)**
- Crosshair position, enemy detection, cover, firing timing, and movement or positioning scores: these need a trained vision model. Adding one is a separate project, and the app does not pretend to measure them.
- Recognition of HUD elements in the game: the HUD analyzer uses the positions you enter.
- Mistake pop-up notifications during play: the overlay shows advice text and speech instead.
- Repeated touch patterns in other apps and thumb-comfort measurement: Android does not let apps read touches made in other apps. Touch analysis covers only the app's own pad.
- Sensitivity from phone resolution or size: those values are recorded, but no validated formula links them to in-game sensitivity.

## Limitations

- View-movement measurement uses whole pixels on an 80x45 grid, so very small corrections are invisible and very fast flicks can be skipped. Scores are estimates.
- Results from a live session are most reliable after at least a minute of real gameplay. Sessions under 30 samples are not saved.
- Android 14 and later show the screen-capture prompt each time, and some devices or game modes may hide frames from capture. If the view score stays at `--`, check that the game is visible on screen.
- The overlay starts activities from a service. This is allowed while the overlay permission is granted, but it has not been tested on the Moto G35.
- Sensitivity recommendations are rule-based estimates. They are not a guarantee of better aim.

## Test checklist

1. **Build:** the debug APK builds without errors.
2. **Install and first run:** the app opens to the dashboard with no crash, and Settings shows the defaults.
3. **Overlay permission:** the Live screen shows *Overlay permission granted* after you allow it.
4. **Live capture:** start the coach, accept the prompt, open any app with moving content for 30 seconds, and confirm the samples counter rises and advice appears.
5. **Pause, resume, stop:** each works from the app, the panel, and the notification. Stop saves a session if there were enough samples.
6. **Overlay:** the bubble drags, the panel expands, and SENSITIVITY and HUD open the right screens.
7. **Mute and voice:** with voice on, advice is spoken at most once per cooldown period. Mute silences it.
8. **Touch:** drag on the pad ten times, save, and confirm the dashboard touch ring updates.
9. **HUD:** change a size, check that findings update, save, and confirm the layout persists after restarting the app.
10. **Sensitivity:** save a profile with values, get a recommendation, apply it, then restore previous and confirm the old values return.
11. **Training:** complete a drag, reaction, and tracking session; confirm each appears in the progress charts.
12. **Privacy check:** on the phone, *Settings > Apps > NEXUS AI > Permissions* shows no internet permission.
