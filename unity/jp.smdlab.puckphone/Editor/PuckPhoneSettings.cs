using UnityEditor;
using UnityEngine;

namespace PuckPhone.Editor
{
    /// <summary>How the finger is shown over the puck's screen.</summary>
    public enum PointerStyle
    {
        [InspectorName("Ring (drawn by PuckPhone)")] Ring,
        [InspectorName("None")] None,
        [InspectorName("App (draws it at PuckPhoneApp.Hover)")] App
    }

    /// <summary>How the app appears to the PuckPhone host; kept in ProjectSettings/PuckPhone.asset.</summary>
    [FilePath("ProjectSettings/PuckPhone.asset", FilePathAttribute.Location.ProjectFolder)]
    public sealed class PuckPhoneSettings : ScriptableSingleton<PuckPhoneSettings>
    {
        [Tooltip("The name shown on the puck; the product name when empty")] public string label = "";
        [Tooltip("The screen in space (Display 2), px; zero for none")] public Vector2Int spaceScreen = new(1280, 720);
        [Tooltip("The screen on a folio case's cover (Display 3), px, such as 600 x 1300; zero for none")] public Vector2Int coverScreen;
        [Tooltip("How the finger is shown over the puck's screen")] public PointerStyle pointer = PointerStyle.Ring;

        [Tooltip("The app's icon opens it alone on the puck, through PuckPhone. Off: as an ordinary app in a window")] public bool openOnPuck = true;

        public void Save() => Save(true);
    }
}
