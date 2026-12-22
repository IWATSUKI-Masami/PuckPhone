using System.Linq;
using System.Xml.Linq;
using UnityEngine;

namespace PuckPhone.Editor
{
    /// <summary>The Android manifest's entry of the PuckPhone service, by which the host finds the app.</summary>
    public static class PuckPhoneManifest
    {
        const string ServiceClass = "jp.smdlab.puckphone.unity.PuckPhoneUnityService";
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

        static bool IsSize(Vector2Int size) => size.x > 0 && size.y > 0;
        static XAttribute Name(string value) => new(Android + "name", value);
        static XElement MetaData(string name, string value) => new("meta-data", Name(Prefix + name), new XAttribute(Android + "value", value));
    }
}
