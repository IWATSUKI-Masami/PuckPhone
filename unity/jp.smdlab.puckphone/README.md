# PuckPhone SDK for Unity

**English** | [日本語](README.ja.md)

A package for making apps in Unity whose screen appears on the XREAL AURA's compute puck (PuckPhone apps).
PuckPhone (the host) shows what your Unity cameras draw on the puck, in space and on a folio case's cover, and delivers touch and tilt.
You need no XR package; the host takes care of XR.

- Checked with: Unity 6000.6.11f1, URP, IL2CPP / ARM64, Vulkan
- Checked on a real AURA: the puck, space and cover screens, touch, tilt, the cover's angle, `PopOut`, and 3D models in space.
  `Hover` and 3D models placed on the puck have not been checked on the device.
- You need: Android Build Support, and PuckPhone (`host`) 0.2 or later installed on the AURA
- There is also a Kotlin SDK, with matching features and names.

## Getting started

1. In **Window > Package Manager > + > Install package from git URL**, enter
   `https://github.com/IWATSUKI-Masami/PuckPhone.git?path=/unity/jp.smdlab.puckphone`
   (or use **Install package from tarball** if you have `jp.smdlab.puckphone-<version>.tgz`).
2. Switch to Android in **File > Build Profiles**.
3. Press "Fix All" in **Edit > Project Settings > PuckPhone**. The app's name and the screen sizes are set here too.
4. Add your scene to the Scene List in Build Profiles and build.
5. Install the APK on the AURA and press its icon. PuckPhone starts behind it and shows this app alone on the puck.
   "Close" in PuckPhone's bar ends it.

The manifest entries (the service and the icon) are added automatically when you build. If PuckPhone is not installed, the icon says that it is needed.
Turn off **Open On Puck** in the settings to have the icon open Unity's ordinary window instead, for example to grant permissions.

**Sample**: import "Ball Tray" from **Samples** in the Package Manager to see the main features (needs URP and the Input System).
Put the `BallTray` scene first in the Scene List and build. To try the cover's screen too, set Cover Screen to 600 x 1300.
The sample does not use `PutModel` / `MoveModel` or `Hover`.

## Screens

Choose where a camera (or Canvas) is shown with its **Target Display**.

| Target Display | Where | Size |
|---|---|---|
| Display 1 | The puck's screen | Portrait, 540 px wide (decided by the host) |
| Display 2 | The large screen in space | Space Screen in the settings. Not shown if 0 |
| Display 3 | The folio case's cover | Cover Screen in the settings (for example 600 x 1300). Not shown if 0 |

To save work, stop the cameras of screens that are not shown, using `IsSpaceShown` / `IsCoverShown`.

## From scripts

```csharp
using PuckPhone;

void Update()
{
    // Things roll the way the puck is tilted (when the camera looks along +z)
    if (PuckPhoneApp.Gravity != Vector3.zero) Physics.gravity = PuckPhoneApp.Gravity;
}
```

| Name | What it is |
|---|---|
| `Gravity` | Gravity as seen from the puck's screen (m/s²). x is positive to the right, y up the screen, z into the screen |
| `IsSpaceShown` / `IsCoverShown` | Whether the screen in space / on the cover is shown |
| `CoverOpeningDeg` | The cover's opening angle (180 = flat, 0 = closed). `null` until it arrives |
| `Hover` | The position of a finger held over the pad without touching. Arrives only when Pointer is set to App |
| `PopOut()` | Makes the screen in space pop out of the puck |
| `ShowModel()` / `HideModel()` | Shows a 3D model (glb, up to 200,000 bytes, 0.01–3 m) on the puck or in space / removes them all |
| `PutModel()` / `MoveModel()` | Puts a 3D model at a position on the screen / moves it. Up to 8 at once, names of 1–64 characters, positions within ±8192 px |
| `Close()` | Ends the app and PuckPhone. Use it instead of `Application.Quit()`, and save first |

Touch arrives as an ordinary touchscreen, so the Input System and uGUI buttons work as they are.
In the Editor, or when the app runs in its ordinary window, no values arrive and the calls do nothing.

For `ShowModel`'s `glb`, rename the `.glb` file to `name.glb.bytes`, import it as a `TextAsset` and pass its `bytes`.

## Please note

- **Leave Resolution Scaling Disabled (the default) and do not use `Screen.SetResolution`.** Otherwise the positions of `PutModel` and `Hover` are off.
- **A sleeping Rigidbody does not wake up when gravity changes direction.** Set `sleepThreshold = 0` on things that roll by tilting.
- Keep the other screens' Canvases out of the cover camera's view (place them apart, or use layers).
- The glasses are see-through, so black and dark colours look transparent. Use a bright background.
- Unity runs as a service without an `Activity`. The soft keyboard, permission requests and plugins that expect an `Activity` (ads, sign-in and
  so on) cannot be used. To get permissions, build once with Open On Puck off, open the app and grant them; they stay when you install the next build over it.
- Closing the app or switching to another one ends the whole Unity process. Save the data you want to keep often. Coming back starts it from the beginning (about 3 seconds).
- Do not enable XR plug-ins such as Android XR in this app.
- The SDK does not yet check that it is really PuckPhone asking for your screens. A malicious app installed on the AURA could pretend to be PuckPhone, and show and operate your app's screens. Until the SDK has this check, we advise against making apps that handle passwords, private notes and the like.
