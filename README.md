# PuckPhone

**English** | [日本語](README.ja.md)

PuckPhone turns the compute puck of the XREAL AURA (Android XR glasses) into a pretend smartphone in your hand.
You stick a film label printed with a pattern onto the puck (A-One 31023, a removable matte film label sold in Japan).
PuckPhone follows the puck with the image tracking of AURA's OS and overlays a phone screen on it. No calibration is needed.
You operate it with the puck's own trackpad.

Demo video (Japanese captions): https://youtu.be/vyUWZKZ6S4s

> **This is an early prototype.** The five demo apps and the Android SDK's sample run on a real AURA.
> The Unity SDK's puck, space and cover screens, touch, tilt, pop-out and 3D in space were also checked on the device (2026-12-22).
> This is not an official product of XREAL or Google.

## Try it

1. Print page 4 of `docs/PuckPhone_Film_A4.pdf` (the starry pattern) at **actual size (100%)** and stick it on the puck's trackpad side.
   Plain paper is fine for a first try.
2. Build `host` and `demoapp` (or `sample`) as described in [Build](#build), and install them on the AURA.
3. Open an app from its own icon (the maze is 「パック迷路」). PuckPhone starts behind it: grant the permissions it asks for, look at the puck,
   and the app's screen appears on it. "Close" in the small bar ends the app and takes you back to the home space.
   Open PuckPhone itself to go through all the apps with "Next app".

## Make an app for it (PuckPhone SDK 0.2)

| | Where | How to install |
|---|---|---|
| Android (Kotlin) | [sdk/README.md](sdk/README.md); the sample is `sample` | From source: `./gradlew :sdk:publishToMavenLocal` |
| Unity (Unity 6.6) | [unity/jp.smdlab.puckphone/README.md](unity/jp.smdlab.puckphone/README.md), with the "Ball Tray" sample | In the Package Manager, **Install package from git URL**: `https://github.com/IWATSUKI-Masami/PuckPhone.git?path=/unity/jp.smdlab.puckphone` |

**Who gets your app's screens:** a PuckPhone app hands over its screens when PuckPhone asks for them. Since SDK 0.2.1, the SDK checks that
it is PuckPhone asking; other apps are given no screens, and their touches are ignored. Rebuild apps made with an older SDK to get this.
The check is by app ID (package name), so on an AURA without PuckPhone, it cannot tell a fake app that has taken the same ID.

## The idea

- **Home screen** (not built yet): the apps installed on the AURA, listed on the puck like a phone's home screen
- **Ordinary apps**: started from the home screen, they open in space (Home Space) as usual
- **PuckPhone apps**: an app with a certain service (`jp.smdlab.puckphone.PHONE_APP`) runs as a phone app on the puck,
  without opening an Activity
- **Trackpad**: receive the puck's trackpad (`IQS9150`, about 58×131 mm, absolute multi-touch) through pointer capture and map it 1:1
  to the screen on the puck. Ordinary apps have turned out not to receive the absolute finger position, so for now the fingertip's
  position comes from hand tracking and the pad gives clicks and scrolling

### A known limit (checked on an AURA, 2026-12-19)

When an app that uses the whole space (Full Space) starts another app, that app opens in Home Space and the first one is hidden
(`visible=false`). Following the puck with a screen needs Full Space, so the puck's screen disappears while an ordinary app is open.
PuckPhone apps are drawn by a service and do not have this limit.

## Layout

| Module | Package | Contents |
|---|---|---|
| `host` | `jp.smdlab.puckphone.host` | The PuckPhone app itself. Enters Full Space with Jetpack XR SceneCore 1.0.1 and shows a panel with the puck's proportions |
| `demoapp` | `jp.smdlab.puckphone.demo` | Five demo apps (maze, memo, video, album, folio case). They draw their UI on the host's panel through `SurfaceControlViewHost`. Includes a preview for ordinary phones ("PuckPhone Demo" in the launcher) |
| `sdk` | — (library) | The SDK. Extend `PuckPhoneAppService` and return a screen from `createScreen`; that is all. The protocol with the host is here too, and `host` uses it. See [sdk/README.md](sdk/README.md) |
| `sample` | `jp.smdlab.puckphone.sample` | The smallest SDK sample (a spirit level: tilt, touch and a screen in space) |
| `unity/` | `jp.smdlab.puckphone` (Unity package) | The Unity SDK. Not part of the Gradle build |

The app's own screens, the comments in some tools and the test notes in `docs/` are partly in Japanese.

### Messages between the host and an app

The host connects to the app's service with a `Messenger` and exchanges these messages (`PuckPhoneProtocol.kt`).

| Message | Direction | Contents |
|---|---|---|
| `MSG_ATTACH` | host → app | The `SurfaceView`'s host token, display ID, width and height (px), and role (puck / space / cover) |
| `MSG_SURFACE_PACKAGE` | app → host | A `SurfacePackage` (the host shows it with `setChildSurfacePackage`) |
| `MSG_TOUCH` | host → app | A `MotionEvent` in the screen's px |
| `MSG_DETACH` | host → app | The screen is gone |
| `MSG_GRAVITY` | host → app | Gravity as seen from the puck (x right, y down the screen, z out of the screen, m/s²), from the puck's own sensor |
| `MSG_FOLD` | host → app | The opening angle of the folio case's cover (180° flat, 0° closed). Sent only to apps with a cover screen |
| `MSG_CLOSE` | app → host | The user is done with the app: PuckPhone closes |

An app's icon starts the host's activity with the action `jp.smdlab.puckphone.OPEN` and the service's component name in the extra
`jp.smdlab.puckphone.extra.SERVICE`. The host then shows that app alone. The SDK's `PuckPhoneLauncherActivity` does this.

### The bar and the test buttons in the host

In ordinary use only a small bar is shown: the app's name, "Space here" (brings the screen in space in front of you), "Tools" and "Close".
Opened from its own icon, PuckPhone also shows "Next app" and "My patterns". "Tools" shows and hides the buttons and the log for testing:

- "Capture (phone)" / "Capture (main)": pointer capture of the trackpad; fingers appear as yellow circles and their coordinates go to the log
- "Sway": moves the panel left and right every frame (press again to stop)
- "Next app" (in the bar): switches the PuckPhone app. `tilt:` in the log shows whether the puck has a gravity sensor and its axes are right
- "Fold": moves the folio cover 180 → 120 → 90 → 30 → 0°
- "Embed clock" / "Launch clock": tries opening the clock app inside a panel in Full Space (`ActivityPanelEntity`), against starting it normally.
  If embedding works, it may get around the limit described above

### Two screens: the puck and space

Besides the puck's screen, an app can have a large screen in space (the memo shows what you typed there).

- Such an app writes the size in the service's meta-data `jp.smdlab.puckphone.SPACE_SCREEN` (for example `1280x720`).
- The host sizes the panel in space from it (1600 px = 1 m), and hides the panel for apps without one.
- `MSG_ATTACH`, `MSG_SURFACE_PACKAGE` and `MSG_DETACH` carry a role (`ROLE_PUCK` / `ROLE_SPACE`). Touch goes to the puck's screen; tilt goes to both.
- The app implements `createScreen` (puck) and `createSpaceScreen` (space) of `PuckPhoneApp`. One object makes both, so they can share state.
- The meta-data `jp.smdlab.puckphone.POINTER` chooses how the finger's position is shown. By default the host draws a yellow ring.
  `none` shows nothing (the maze, which is played by tilting). `hover` draws no ring and sends `ACTION_HOVER_MOVE` / `ACTION_HOVER_EXIT`
  as `MSG_TOUCH` (the memo lights up the key you are about to press).
- A press is taken from the pad's click first, with the fingertip's height as a help (`PressFilter`, `FingerCursor.Press`).
  The height can read several mm too deep depending on the place, so both the value and the recent rise or fall are used.
  The threshold depends on the film: −4 mm for ArUco; for the patterns, below +1 mm after a drop of at least 4 mm from the recent highest point.
  With the patterns a touching finger reads shallow (around −1 mm), and the ArUco threshold left keys and buttons unresponsive.
  If the system's touch and the fingertip's arrive separately while the finger stays down, they count as one press.

### The cover's screen (folio case, the third screen)

The inside of a folio case's cover can hold one more screen, so that opening it gives a two-page spread to the left of the puck.

- The app writes the size in the meta-data `jp.smdlab.puckphone.COVER_SCREEN` (for example `600x1300`, the same px/mm as the puck's screen).
  The role is `ROLE_COVER`. The app implements `createCoverScreen` and receives the opening angle in `onFold`.
- The host makes the cover's panel a child of the puck's panel and turns it by `180 − opening angle` about the left long edge, the hinge
  (`Folio.coverPose`). Below 15° it is hidden. At 90° you would see the cover edge-on, so hold the whole puck turned by half the opening
  angle, as when looking into an open book (`Folio.holdTurnDeg`).
- **The opening angle is read from the cover's pattern (terrazzo) or its ArUco film (IDs 88–95)** when it is seen together with the puck.
  When it is not seen, the "Fold" button moves it (180 → 120 → 90 → 30 → 0°, 120° per second).

## The demo apps

The parts of `demoapp` that need no device have unit tests (`testDebugUnitTest`: demoapp 80, host 173, sdk 18, sample 5).
The screens can be tried on an ordinary Android phone with only the demo app installed; the phone's tilt stands in for the puck's.

| Package | Contents |
|---|---|
| `demo.maze` | Maze: generates a perfect maze (depth-first search), 2D physics of a steel ball (rolling resistance, rest, bouncing, no tunnelling), tilt to acceleration, temporary walls drawn with a finger, goal and time |
| `demo.keyboard` | Thumb keyboard: the phone's QWERTY layout, the key is decided where the finger lifts (two thumbs followed separately), romaji to hiragana, memo editing |
| `demo.video` | Video remote: the video on a large screen in space, the remote on the puck (seek bar, −10 s, play, +10 s, a pad for fine seeking, volume, chapters). It plays videos on the device; open "PuckPhone Demo" from the launcher once to grant access |
| `demo.folio` | Two screens in a folio case: a recipe. **Opened flat**, the cover (left page) lists ingredients and steps and the puck (right page) shows the current step with back / next. **Half open** (25–145°), the cover shows the step large and the puck becomes two large buttons. **Closed**, nothing is shown. The borders have a 5° margin so that it does not flicker |
| `demo.album` | Pop-out album: photos and 3D models listed on the puck. Tap a 3D model and it stands on the puck's screen (the host shows the glTF with SceneCore). Flick up and a photo jumps to the screen in space, or a 3D model grows in space (up to 18 cm just above the puck, 50 cm when placed away with "Space here"). Flick down to bring it back. Photos are the device's own (READ_MEDIA_IMAGES); 3D models are `assets/models/*.glb` (the test house is made by `tools/make_house_glb.py`, up to 200 kB) |

## Following the puck (switched with the "Film" button in "Tools")

| | Pattern (default) | ArUco |
|---|---|---|
| Film | Starry or terrazzo (pages 4 and 5 of `docs/PuckPhone_Film_A4.pdf`). Either works on the puck, but when both are seen the starry one is taken as the puck (press "Follow puck" twice after swapping films) | Pages 1–3 of the same PDF, the back, the folio's cover |
| How | The OS's image tracking (Jetpack XR `AugmentedImage`, `PatternTracker.kt`) | The app searches the camera image with OpenCV (`PuckTracker.kt`) |
| Calibration (AuraCalib, alignment by finger or hand) | **Not needed** | Needed |
| Permissions | `SCENE_UNDERSTANDING_COARSE`, `HEAD_TRACKING` | `CAMERA`, `HEAD_TRACKING` |
| Cannot do | The back | — |
| "Assist" button | Lead + gyro facing (default) → none → lead only | Help from the capture time and the gyro |

Patterns are the default because, of four kinds of film compared on a desk, they had the smallest scatter of position and tilt (2026-12-22).

Worn on an AURA (2026-12-22), the screen follows slightly behind when the puck moves, lands almost exactly on it when it stops, and keeps
following with much of the pattern hidden. The accuracy for each hidden share has not been measured.

**When the puck is out of sight** (`PuckScreenPlace.kt`), its screen stays where it was for about a second, faint. If the puck is still not seen,
the screen floats about 55 cm before your eyes, a little below the gaze and larger, and stands still in the room; it comes along only when you look
elsewhere for a while. When the puck is seen again, the screen glides back onto it. The screen in space stays where it was.
Just after the start, nothing is shown for up to 3 seconds while the puck is being found.

**The delay is reduced by predicting ahead** (`PoseLead.kt`, 70 ms). In a 75-second hand-held recording, the OS's position arrived about 90 ms
behind the puck's gyro and was updated about 28 times a second (drawing: 72). Computed on that recording, assuming a 90 ms delay, the 70 ms lead
cuts the mean error while moving from 14.1 mm to 5.9 mm, the tilt error from 5.9° to 3.3°, and the error at a sudden stop from 6.0 mm to 4.9 mm.
Nothing changes while still. The delay until the display lights up could not be measured and is not included. Of 70 ms, 100 ms and none,
70 ms looked the most natural when worn.

**The facing comes from the puck's gyro** (`GyroFacing.kt`), because while moving, the OS sometimes returns a facing that is far off
(up to 80° or more) for 1 to 4 seconds. The OS's facing is only used to decide which way the gyro's reference points in the world, and is
dropped when it disagrees with gravity by more than 8°. Replaying the recordings, the disagreement with gravity fell from at most 74° to 3.6°,
and the wrong facings were no longer seen when worn. If the gyro keeps disagreeing, for example when the film is not on the puck or is upside
down, it falls back to the OS's facing (within 6 seconds).

Finger presses are judged with the position before prediction. To measure again, use `tools/pose_lag.py` (see the comment at its top).

**If the puck is not found, fully close other apps that use image tracking.** It repeatedly was not found while such an app stayed in the
background, and was found once that app was closed. The cause is not settled; both apps' images seem to stay registered in the OS.

The pattern images `docs/film_patterns/*.png` are put into the app as they are. If you remake them, print and build again.

### Use your own picture as the pattern

Open it with the "My patterns" button, or 「PuckPhone の絵柄」 in the app list. This screen is in Japanese.

1. Choose a picture, or send one from another app's Share menu. Adjust its size and position, and a grade for how easy it is to follow (◎ / △ / ×) appears with advice.
2. Name it and register it (「登録」), up to 4. A × can be registered too, but not a picture that looks just like one already registered.
3. Save the printable PDF (「印刷用 PDF」) to Downloads, print it at actual size (100%), and stick it on the puck with TOP up.
4. Return to PuckPhone. If you swapped films, press "Follow puck" twice.

Your patterns are for the puck; the folio's cover stays terrazzo. Pictures are kept on the device and never sent anywhere.

The grade (`PatternQuality.kt`) is an estimate from the picture alone: whether detail covers the whole face, repeats, is symmetric top to bottom
or too fine, and how strong the contrast is. Its limits were set by comparing with how often SIFT features found 30 patterns in synthetic shots
(18 conditions). The OS's tracking works differently, so results can differ. On an AURA, the terrazzo picture registered this way was followed by
a build without the built-in patterns. Photos and other pictures have not been checked.

## Films for the puck

`docs/PuckPhone_Film_A4.pdf` (remake it with `python tools/make_puck_film.py docs/PuckPhone_Film_A4.pdf`).
Print at **actual size (100%)** on A-One 31023 (removable film label, for laser printers) and check the 100 mm scale with a ruler.

- **Pages 4–5: the patterns, without ArUco.** **Starry** (white dots and sparkles on black) and **terrazzo** (dark chips on white), made by
  `tools/film_patterns.py`. All three outline sizes are cut from the middle of the same pattern.
- **Page 1: ArUco, 21 mm markers in 2×5 (IDs 24–33).** Three outline sizes (56×129, 58×131, 60×133 mm, 6 mm corner radius); cut on the dotted line.
  If none fits, measure the face and adjust. The short strip below (58×54 mm, IDs 24–27) is for trying the tracking before cutting.
- **Page 2: smaller and more, 15 mm in 3×7 (IDs 50–70).** Harder to hide with a finger, but the puck must be held a little closer.
- **Page 3: with finger marks.** Page 2 with the four corner markers and the middle one (IDs 50, 52, 60, 68, 70) replaced by marks 1–5, to measure and
  correct the tracking with the tracked fingertip as a ruler. The crosses are at (±17.5, ±52.5) mm and (0, 0) mm from the pad's centre.
- The dictionary is ArUco **4x4_100**. IDs run left to right, top to bottom, with "TOP ^" up. All visible corners are solved together as a board, so
  it keeps following with a few markers hidden. Markers need one module of white around them.
- The PDF was rendered at 300 dpi and read with OpenCV to check that every marker is found with the right ID and size.
- Comparison under synthetic conditions (`python tools/match_film.py simulate`): ArUco and starry were found in all 24 conditions with a corner error
  of about 1 px. Terrazzo was lost in one, with up to 6 px of error far away. With the OS's image tracking the two patterns differ little.
  Motion blur, lighting and film glare are not simulated; compare real recordings with `python tools/match_film.py video <recording> starry`.

### Pattern spread (puck + folio cover)

`docs/PuckPhone_Film_Spread_A4.pdf` (`python tools/make_puck_film.py spread docs/PuckPhone_Film_Spread_A4.pdf`). One A4 sheet with, from the left,
the puck (starry, 58×131 mm), a spare, and the inside of the cover (terrazzo, 60×133 mm). Stick them with TOP at the same end.
When both patterns are seen, the cover's opening angle is read from the terrazzo and the cover's screen moves with it (only for apps with a cover
screen; in the demos, the folio case). It is not used when the two differ by more than 25° in their upright direction. The cover screen's position is
computed from the hinge and the angle. When the cover is not seen, the last angle stays, and the "Fold" button also moves it.

### Back film (prototype)

`docs/PuckPhone_Film_Back_A4.pdf` (`python tools/make_puck_film.py back docs/PuckPhone_Film_Back_A4.pdf`), for trying whether the puck can still be
followed when turned over.

- **24 mm in 2×4 (IDs 80–87).** The IDs tell the back from the front.
- The back has not been measured yet, so there are three sizes (60×133, 63×138, 66×143 mm, 8 mm corner radius).
- Point "TOP ^" to the same end as on the front and stick it straight in the middle. Do not cover the cable's port.
- In synthetic images it was found in all conditions, with about the same pose error as the front ArUco (median 1.3 mm and 0.4° at 210 px).
- Tracking that joins front and back as one object does not exist yet.

### Folio cover with ArUco (prototype)

`docs/PuckPhone_Film_Folio_A4.pdf` (`python tools/make_puck_film.py folio docs/PuckPhone_Film_Folio_A4.pdf`), for trying a folio case made of cardboard.

- Inside of the cover: **24 mm in 2×4 (IDs 88–95)**, the same three sizes as the back film. The outside gets the back film (IDs 80–87).
- To make it: stick the inside film on one face of a card (about 1 mm thick, the size of the puck's back) and the back film on the other, with TOP
  at the same end. Tape it as a hinge to the puck's **left long edge**, so that the puck is the right page of a book. Leave a gap for the puck's thickness.
- Opening angle = 180° − (the angle between the normals of the front film and the cover): 180° flat, 0° closed.
  `python tools/match_film.py folio <recording> <lens.json>` writes the angle every 5 frames to a CSV.
- In synthetic images (`python tools/match_film.py simulate-folio`), **both were found from 90 to 180°, with a median angle error of 0.4–1.3° and at most 3°**.
  At 60° about half were lost, and at 30° the inside is too slanted to see. "Closed" is judged by the inside disappearing and the outside appearing.

## Help for ArUco tracking (capture time, gyro, gravity)

Works only with ArUco. It reduces the error between capture and display with the head pose at the capture time and the puck's orientation sensor
(orientation only, not position). Compare it with the "Assist" button. How it works and how to check it: `docs/device-test-gyro.md` (Japanese).
Computed on a device recording, the orientation error while turning falls from 7.8° to 0.9° (2026-12-22). It has not been compared by eye.

## Camera calibration (only for ArUco)

ArUco tracking needs two calibrations: (1) the camera's lens (focal length, centre, distortion) and (2) where the camera is relative to the eyes.
Without (1), the puck's distance and tilt are wrong however well it is followed. (2) is needed because the glasses are optical see-through.

(1) and the recordings are done with a separate app, [AuraCalib](https://github.com/IWATSUKI-Masami/AuraCalib). Any app on the AURA can read the result
from `content://jp.smdlab.auracalib.lens/camera`. See its README.

To compare films on a PC, record with AuraCalib's raw image recording and pull the files together with the calibration:

```powershell
& $adb pull /sdcard/Android/data/jp.smdlab.auracalib/files/captures
& $adb pull /sdcard/Android/data/jp.smdlab.auracalib/files/lens.json
python tools/match_film.py frames captures/<recording> starry lens.json
python tools/match_film.py frames captures/<recording> aruco  lens.json
```

- `match_film.py frames` prints the share found, the reprojection error, the distance and the **jump of the pose per frame** (for a still recording, the
  screen's shake), and writes per-frame values to `track_<pattern>.csv`. Record (1) the puck still for about 10 seconds at about 40 cm, and (2) moving as in
  normal use, including the edge of the view, far away, and hidden by a thumb.
- In synthetic still images at the edge of the view, using the distortion gave a 0.37 px error and 0.25° of shake. Ignoring it gave 0.84 px, a 36 mm error in
  distance and about twice the shake.

## Build

You need JDK 17 or later and the Android SDK (platform 36). Open this folder in Android Studio, or set `JAVA_HOME` and `ANDROID_HOME` and run:

```bash
./gradlew assembleDebug                         # in PowerShell on Windows: .\gradlew assembleDebug
```

Without Android Studio, on Windows with Unity 6000.6.11f1, you can use the JDK 17, Android SDK and Gradle 9.3.1 that come with Unity
(this is why the Android Gradle Plugin is 9.1.1, the same as Unity's). Write the path of Unity's SDK as `sdk.dir` in `local.properties`, then in Git Bash:

```bash
./gradlew.sh assembleDebug                      # runs with Unity's JDK and Gradle (see gradlew.sh)
./gradlew.sh :demoapp:testDebugUnitTest         # unit tests
./gradlew.sh :host:testDebugUnitTest            # the host's unit tests
```

```powershell
$adb = "C:\Program Files\Unity\Hub\Editor\6000.6.11f1\Editor\Data\PlaybackEngines\AndroidPlayer\SDK\platform-tools\adb.exe"
& $adb install -r demoapp\build\outputs\apk\debug\demoapp-debug.apk
& $adb install -r host\build\outputs\apk\debug\host-debug.apk
& $adb shell am start -n jp.smdlab.puckphone.host/.MainActivity
& $adb logcat -s PuckPhone PuckPhoneSdk PuckPhoneDemo
```

## Related work and thanks

- [AuraCalib](https://github.com/IWATSUKI-Masami/AuraCalib): calibrates AURA's camera (used only for ArUco)
- The image tracking was written with the help of the technical article
  [XREAL AURA × Android XR](https://1planet.co.jp/tech-blog/xreal-aura-android-xr-oneplanet-2612-22) (Japanese) by 徳山禎男 (Tokuyama, [@tokufxug](https://x.com/tokufxug)) of OnePlanet

## License

| What | License | Commercial use |
|---|---|---|
| The PuckPhone app itself (`host`) | [PolyForm Noncommercial 1.0.0](host/LICENSE.md) ([notes and an additional permission](host/NOTICE.md)) | Not allowed, except to develop, test and demonstrate apps for PuckPhone, including commercial apps |
| The SDK (`sdk`, `unity`), demos, sample and everything else | [MIT](LICENSE) | Allowed |
| The film patterns (starry, terrazzo) | [CC BY-NC 4.0 with an additional permission](LICENSE-PATTERNS.md) | Selling is not allowed |

To use the app commercially, or to make products with the patterns, please ask in Issues.
