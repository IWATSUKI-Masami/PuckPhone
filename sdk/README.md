# PuckPhone SDK (Kotlin / Android)

**English** | [日本語](README.ja.md)

A library for making apps whose screen appears on the XREAL AURA's compute puck (PuckPhone apps).
Return an ordinary Android `View`, and PuckPhone (the host) shows it on the puck and in space and delivers touch and tilt.
You need neither knowledge of XR nor any XR library.

- You need: JDK 17 or later, the Android SDK (platform 36), minSdk 34, compileSdk 36 or later, Kotlin, and PuckPhone (`host`) installed on the AURA
- Smallest sample: [`../sample`](../sample) (a spirit level). Everything in use: [`../demoapp`](../demoapp)

## 1. Add the library

To use it on the same PC, publish it once from this repository.

```bash
./gradlew :sdk:publishToMavenLocal
```

In the project that uses it:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories { mavenLocal(); google(); mavenCentral() }
}
// app/build.gradle.kts
dependencies { implementation("jp.smdlab.puckphone:sdk:0.2.0") }
```

To pass it as a file, run `./gradlew :sdk:assembleRelease`, put `sdk/build/outputs/aar/sdk-release.aar` in `app/libs/`, and write
`implementation(files("libs/sdk-release.aar"))`.

## 2. Write the app

```kotlin
import android.content.Context
import android.view.View
import android.widget.Button
import jp.smdlab.puckphone.sdk.PuckPhoneApp
import jp.smdlab.puckphone.sdk.PuckPhoneAppService

class HelloApp : PuckPhoneApp {
    override fun createScreen(context: Context): View =
        Button(context).apply {
            text = "Press me"
            setOnClickListener { text = "Pressed!" }
        }
}

class HelloAppService : PuckPhoneAppService() {
    override val app = HelloApp()   // if it needs a Context: by lazy { HelloApp(this) }
}
```

## 3. Register it in the manifest

```xml
<service
    android:name=".HelloAppService"
    android:exported="true"
    android:label="Hello">
    <intent-filter>
        <action android:name="jp.smdlab.puckphone.PHONE_APP" />
    </intent-filter>
</service>
```

`label` is the name shown by the host.

Give the app an icon as well. Pressing it starts PuckPhone behind it and shows this app alone on the puck.
If PuckPhone is not installed, a message says that it is needed.

```xml
<activity
    android:name="jp.smdlab.puckphone.sdk.PuckPhoneLauncherActivity"
    android:exported="true"
    android:label="Hello">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
</activity>
```

Install the APK on the AURA and press the icon. "Close" in PuckPhone's bar ends the app; the app can also end itself with `PuckHost.closeApp()`.
For several PuckPhone apps in one APK, give each an `activity-alias` with the meta-data `jp.smdlab.puckphone.SERVICE`
(the service's class name), as in [the demo's manifest](../demoapp/src/main/AndroidManifest.xml).
Opened from its own icon, PuckPhone shows every installed app in turn with "Next app".

## What you can do

| To do this | Write this |
|---|---|
| The puck's screen (portrait, 540 px wide) | Return a `View` from `createScreen` |
| Touch (the puck's screen only) | Ordinary `View` touch handling: `onTouchEvent`, `setOnClickListener` and so on |
| Tilt | Implement `GravityListener` on the screen's `View` (or a child `View` inside it) |
| A large screen in space | Return a `View` from `createSpaceScreen` and write its size in the meta-data `SPACE_SCREEN` |
| Make the screen in space pop out of the puck | `PuckHost.popOut()` |
| 3D models (glb, up to 200,000 bytes) | `PuckHost.showModel()`, or `putModel()` / `moveModel()` to choose the position on the screen |
| The folio cover's screen | `createCoverScreen` and the meta-data `COVER_SCREEN`; the opening angle comes to `onFold` |
| End the app from inside it | `PuckHost.closeApp()` |
| Clean up at the end | `close()` |

You receive `PuckHost` in `onHost`. When the puck's screen goes away it is called with `null`, so do not hold on to it.
It has not arrived yet inside `createScreen`; it comes after the screen is shown.

Limits for 3D models (beyond them the model is not shown, and only the host's log says so): the size in `showModel` is 0.01–3 m.
`putModel` / `moveModel` take up to 8 models at once, names of 1–64 characters and positions within ±8192 px.

Meta-data for the service (put `jp.smdlab.puckphone.` before the name):

| Name | Value | Meaning |
|---|---|---|
| `SPACE_SCREEN` | such as `1280x720` | Size of the screen in space (px). Without it there is none |
| `COVER_SCREEN` | such as `600x1300` | Size of the cover's screen (px). Without it there is none |
| `POINTER` | `none` / `hover` | Show no ring at the finger / the app shows the position itself (hover events arrive). Without it the host draws a ring |

## Direction of tilt

`onGravity(x, y, z)` is gravity as seen from the puck's screen (m/s²). x is positive to the right, y **down the screen**, and z out of the screen.
Flat on a desk it is `(0, 0, -9.81)`; held upright, `(0, 9.81, 0)`.
The signs differ from Android's gravity sensor, so you can use it directly as a game's gravity.

## Try it without an AURA

Make an activity that extends `PuckPhonePreviewActivity` and put it in the launcher. It runs on an ordinary Android phone (Android 14 or later),
and the phone's tilt stands in for the puck's.

```kotlin
class PreviewActivity : PuckPhonePreviewActivity() {
    override val apps = listOf(Entry("Hello") { HelloApp() })
}
```

Give this activity `android:screenOrientation="portrait"` in the manifest; in landscape the tilt's direction is off.
The screen's size in px, 3D models and showing things in space are not reproduced. Check sizes on the AURA.

## Please note

- The glasses are see-through, so black and dark colours look transparent. Use a bright background.
- Screens are made by a service and there is no `Activity`. Dialogs, permission requests and the soft keyboard cannot be used.
  Get permissions beforehand in a separate `Activity`, such as the preview.
- Jetpack Compose screens (`ComposeView`) have not been tried. Without an `Activity` they are not expected to work as they are.
- The service ends when the user closes the app or switches to another one. Save the data you want to keep.
- The same screen may be made again. Return a new `View` from `createScreen` and the others each time, and keep the app's state in `PuckPhoneApp`, not in the `View`.
- The SDK does not yet check that it is really PuckPhone asking for your screens. The service is `exported`, so a malicious app installed on the AURA could pretend to be PuckPhone, and show and operate your app's screens. Until the SDK has this check, we advise against making apps that handle passwords, private notes and the like.

## License

The SDK is [MIT](../LICENSE), so you can put it in paid apps. PuckPhone itself (`host`) has [a different, noncommercial license](../host/NOTICE.md),
but you may use it to develop, test and demonstrate your apps, including commercial ones.
