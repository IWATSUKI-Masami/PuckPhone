using System.Linq;
using System.Xml.Linq;
using UnityEngine;

namespace PuckPhone.Editor
{
    /// <summary>The Android manifest's entries: the service by which the host finds the app, and the app's icon.</summary>
    public static class PuckPhoneManifest
    {
        const string ServiceClass = "jp.smdlab.puckphone.unity.PuckPhoneUnityService";
        const string IconClass = "jp.smdlab.puckphone.unity.PuckPhoneLauncherActivity";
        const string UnityWindow = "com.unity3d.player.UnityPlayerActivity";
        const string Main = "android.intent.action.MAIN", Launcher = "android.intent.category.LAUNCHER";
        const string Prefix = "jp.smdlab.puckphone.";
        static readonly XNamespace Android = "http://schemas.android.com/apk/res/android";

        /// <summary>Adds the service, in place of one from an earlier build: Unity may keep the generated project.</summary>
        public static void SetService(XElement application, string label, Vector2Int space, Vector2Int cover, PointerStyle pointer)
        {
            application.Elements("service").Where(s => (string)s.Attribute(Android + "name") == ServiceClass).Remove();
            var service = new XElement("service",
                Name(ServiceClass),
                new XAttribute(Android + "exported", "true"),
                // Unity ends its process when its player is destroyed, and holds one player in a process
                new XAttribute(Android + "process", ":puckphone"),
                new XAttribute(Android + "label", label),
                new XElement("intent-filter", new XElement("action", Name(Prefix + "PHONE_APP"))));
            if (IsSize(space)) service.Add(MetaData("SPACE_SCREEN", $"{space.x}x{space.y}"));
            if (IsSize(cover)) service.Add(MetaData("COVER_SCREEN", $"{cover.x}x{cover.y}"));
            if (pointer != PointerStyle.Ring) service.Add(MetaData("POINTER", pointer == PointerStyle.None ? "none" : "hover"));
            application.Add(service);
        }

        /// <summary>
        /// The app's icon opens it on the puck, in place of Unity's own window; or Unity's window again, as Unity may
        /// keep the generated project of an earlier build.
        /// </summary>
        public static void SetIcon(XElement application, string label, bool onPuck)
        {
            var ours = application.Elements("activity").Where(a => Is(a, IconClass)).ToList();
            ours.Remove();
            var filters = application.Elements().Where(e => e.Name == "activity" || e.Name == "activity-alias")
                .Elements("intent-filter").Where(f => f.Elements("action").Any(a => Is(a, Main))).ToList();
            if (!onPuck)
            {
                if (ours.Count == 0) return;
                foreach (var filter in filters.Where(f => Is(f.Parent, UnityWindow) && !f.Elements("category").Any(c => Is(c, Launcher))))
                    filter.Add(new XElement("category", Name(Launcher)));
                return;
            }
            filters.Elements("category").Where(c => Is(c, Launcher)).Remove();
            application.Add(new XElement("activity",
                Name(IconClass),
                new XAttribute(Android + "exported", "true"),
                new XAttribute(Android + "label", label),
                new XAttribute(Android + "excludeFromRecents", "true"),
                new XAttribute(Android + "taskAffinity", ""),
                new XAttribute(Android + "theme", "@android:style/Theme.Translucent.NoTitleBar"),
                new XElement("intent-filter",
                    new XElement("action", Name(Main)),
                    new XElement("category", Name(Launcher)))));
        }

        static bool Is(XElement element, string name) => (string)element.Attribute(Android + "name") == name;
        static bool IsSize(Vector2Int size) => size.x > 0 && size.y > 0;
        static XAttribute Name(string value) => new(Android + "name", value);
        static XElement MetaData(string name, string value) => new("meta-data", Name(Prefix + name), new XAttribute(Android + "value", value));
    }
}
