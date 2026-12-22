using System;
using System.Runtime.CompilerServices;
using UnityEngine;
using UnityEngine.Scripting;

// Linked even into an app that never names the class, as the link below opens the other displays
[assembly: AlwaysLinkAssembly]
[assembly: InternalsVisibleTo("jp.smdlab.puckphone.tests")]

namespace PuckPhone
{
    /// <summary>Where <see cref="PuckPhoneApp.ShowModel"/> shows a model.</summary>
    public enum ModelPlace
    {
        /// <summary>Standing on the puck's screen.</summary>
        Puck = 0,
        /// <summary>Where the space screen is.</summary>
        Space = 1
    }

    /// <summary>
    /// What the PuckPhone host tells a Unity app, and what the app may ask of it.
    /// A camera's Target Display chooses the screen: Display 1 the puck, Display 2 the screen in space, Display 3 the
    /// folio case's cover. Touches on the puck come through the Input System as an ordinary touchscreen.
    /// Outside PuckPhone (the Editor, the app's own window) nothing is told and requests do nothing.
    /// </summary>
    public static class PuckPhoneApp
    {
        public const int PuckDisplay = 0, SpaceDisplay = 1, CoverDisplay = 2;

        /// <summary>The largest model the host takes, bytes.</summary>
        public const int MaxModelBytes = 200_000;

        // The service's state array, as in PuckPhoneUnityService.java
        const int GravityX = 0, GravityY = 1, GravityZ = 2, SpaceShown = 3, CoverShown = 4, Opening = 5, HoverX = 6, HoverY = 7;
        const int StateLength = 8;

        /// <summary>
        /// The world's gravity as the puck's screen sees it, m/s²: x right, y up the screen, z into the screen,
        /// so it suits a camera that looks along +z. Zero until the host has told it.
        /// </summary>
        public static Vector3 Gravity { get; private set; }

        /// <summary>Whether the host shows the screen in space (Display 2).</summary>
        public static bool IsSpaceShown { get; private set; }

        /// <summary>Whether the host shows the screen on the folio case's cover (Display 3).</summary>
        public static bool IsCoverShown { get; private set; }

        /// <summary>
        /// How far the folio cover is open, degrees: 180 flat beside the puck, 90 standing, 0 closed. Null until the
        /// host has told it, which it does for an app with a cover screen.
        /// </summary>
        public static float? CoverOpeningDeg { get; private set; }

        /// <summary>
        /// The finger over the puck's screen without touching it, in screen pixels as a touch's; null for none.
        /// Told only with the pointer setting <c>App</c>.
        /// </summary>
        public static Vector2? Hover { get; private set; }

        /// <summary>Flies the space screen out of the puck to its place in space.</summary>
        public static void PopOut() => Call("popOut");

        /// <summary>Shows a 3D model, one at a time, on the puck or in space.</summary>
        /// <param name="key">names the model, so the host can keep it loaded</param>
        /// <param name="glb">glTF binary, at most <see cref="MaxModelBytes"/></param>
        /// <param name="sizeM">the model's largest side, m: 0.01 to 3</param>
        public static void ShowModel(string key, byte[] glb, ModelPlace place, float sizeM) =>
            Call("showModel", key, ToJava(glb), (int)place, sizeM);

        /// <summary>Takes every 3D model away (the shown one and the placed ones).</summary>
        public static void HideModel() => Call("hideModel");

        /// <summary>
        /// Puts a 3D model on the puck's screen in the slot <paramref name="key"/>, replacing what was there. The model
        /// is built in the screen's pixels, +y up the screen and +z out of it. The host takes 8 slots.
        /// </summary>
        /// <param name="at">screen pixels, as a touch's position</param>
        /// <param name="height">pixels out of the screen</param>
        public static void PutModel(string key, byte[] glb, Vector2 at, float height = 0) =>
            Call("putModel", key, ToJava(glb), at.x, FlipY(at.y, Screen.height), height);

        /// <summary>Moves the model in the slot <paramref name="key"/> (as <see cref="PutModel"/>).</summary>
        public static void MoveModel(string key, Vector2 at, float height = 0) =>
            Call("moveModel", key, at.x, FlipY(at.y, Screen.height), height);

        /// <summary>
        /// Ends the app, as the user asked in it: PuckPhone closes, and the app's process ends. Save first.
        /// Use it instead of <see cref="Application.Quit()"/>.
        /// </summary>
        public static void Close() => Call("close");

        /// <summary>Between the host's screen pixels (y down) and Unity's (y up), either way.</summary>
        internal static float FlipY(float y, float screenHeight) => screenHeight - y;

        /// <summary>From the host's screen frame (y down, z toward the eyes) to Unity's (y up, z away from them).</summary>
        internal static Vector3 ToUnity(float x, float y, float z) => new(x, -y, -z);

        internal static void Read(float[] state, float screenHeight)
        {
            if (state == null || state.Length != StateLength)
                throw new ArgumentException("PuckPhone: the service and PuckPhoneApp are of different versions.");
            Gravity = ToUnity(state[GravityX], state[GravityY], state[GravityZ]);
            IsSpaceShown = state[SpaceShown] > 0f;
            IsCoverShown = state[CoverShown] > 0f;
            CoverOpeningDeg = float.IsNaN(state[Opening]) ? null : Mathf.Clamp(state[Opening], 0f, 180f);
            Hover = float.IsNaN(state[HoverX]) ? null : new Vector2(state[HoverX], FlipY(state[HoverY], screenHeight));
        }

        /// <summary>Checked here, as the host only logs a model it cannot take. Java's bytes are signed.</summary>
        internal static sbyte[] ToJava(byte[] glb)
        {
            if (glb == null || glb.Length == 0) throw new ArgumentException("PuckPhone: the model is empty.", nameof(glb));
            if (glb.Length > MaxModelBytes)
                throw new ArgumentException($"PuckPhone: the model is {glb.Length} bytes; the host takes {MaxModelBytes}.", nameof(glb));
            var signed = new sbyte[glb.Length];
            Buffer.BlockCopy(glb, 0, signed, 0, glb.Length);
            return signed;
        }

#if UNITY_ANDROID && !UNITY_EDITOR
        static AndroidJavaClass service;
        static AndroidJavaClass Service => service ??= new AndroidJavaClass("jp.smdlab.puckphone.unity.PuckPhoneUnityService");

        static void Call(string method, params object[] arguments) => Service.CallStatic(method, arguments);

        internal static void Poll() => Read(Service.CallStatic<float[]>("readState"), Screen.height);

        [Preserve, RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.BeforeSceneLoad)]
        static void Begin()
        {
            var link = new GameObject("PuckPhone") { hideFlags = HideFlags.HideInHierarchy };
            UnityEngine.Object.DontDestroyOnLoad(link);
            link.AddComponent<PuckPhoneLink>();
        }
#else
        static void Call(string method, params object[] arguments) { }
#endif
    }

#if UNITY_ANDROID && !UNITY_EDITOR
    /// <summary>Reads the host's news before the app's scripts run, and opens the other displays once they exist.</summary>
    [DefaultExecutionOrder(-10000)]
    sealed class PuckPhoneLink : MonoBehaviour
    {
        void Update()
        {
            PuckPhoneApp.Poll();
            if (PuckPhoneApp.IsSpaceShown) Open(PuckPhoneApp.SpaceDisplay);
            if (PuckPhoneApp.IsCoverShown) Open(PuckPhoneApp.CoverDisplay);
        }

        static void Open(int index)
        {
            if (index < Display.displays.Length && !Display.displays[index].active) Display.displays[index].Activate();
        }
    }
#endif
}
