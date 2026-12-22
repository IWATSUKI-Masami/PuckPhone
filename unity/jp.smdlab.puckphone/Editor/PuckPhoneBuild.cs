#if UNITY_ANDROID
using System.IO;
using System.Linq;
using System.Xml.Linq;
using UnityEditor;
using UnityEditor.Android;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEngine;

namespace PuckPhone.Editor
{
    /// <summary>Checks the settings before an Android build, and puts the service into the generated project.</summary>
    sealed class PuckPhoneBuild : IPreprocessBuildWithReport, IPostGenerateGradleAndroidProject
    {
        public int callbackOrder => 0;

        public void OnPreprocessBuild(BuildReport report)
        {
            if (report.summary.platform != BuildTarget.Android) return;
            var missing = PuckPhoneSetup.Missing.Select(r => r.Text).ToList();
            if (missing.Count > 0)
                throw new BuildFailedException($"PuckPhone needs: {string.Join("; ", missing)}. Press Fix All in Project Settings > PuckPhone.");
        }

        public void OnPostGenerateGradleAndroidProject(string path)
        {
            var file = Path.Combine(path, "src/main/AndroidManifest.xml");
            var manifest = XDocument.Load(file);
            var application = manifest.Root?.Element("application")
                ?? throw new BuildFailedException("PuckPhone: the Android manifest has no application element.");
            var settings = PuckPhoneSettings.instance;
            var label = string.IsNullOrWhiteSpace(settings.label) ? Application.productName : settings.label;
            PuckPhoneManifest.SetService(application, label, settings.spaceScreen, settings.coverScreen, settings.pointer);
            PuckPhoneManifest.SetIcon(application, label, settings.openOnPuck);
            manifest.Save(file);
            KeepFromShrinking(Path.Combine(path, "proguard-unity.txt"));
        }

        /// <summary>C# calls the service's static methods by name, which R8 cannot see.</summary>
        static void KeepFromShrinking(string rules)
        {
            const string keep = "-keep class jp.smdlab.puckphone.unity.** { *; }";
            if (File.Exists(rules) && File.ReadAllText(rules).Contains(keep)) return;
            File.AppendAllText(rules, "\n" + keep + "\n");
        }
    }
}
#endif
