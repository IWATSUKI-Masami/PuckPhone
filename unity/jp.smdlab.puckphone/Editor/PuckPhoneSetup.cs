using System;
using System.Collections.Generic;
using System.Linq;
using UnityEditor;
using UnityEditor.Build;
using UnityEngine;

namespace PuckPhone.Editor
{
    /// <summary>The project settings a PuckPhone app needs, and how to set each.</summary>
    public static class PuckPhoneSetup
    {
        /// <summary>AURA's Android. The service needs at least 33 (typed parcelables).</summary>
        const int MinSdk = 34;

        public sealed class Requirement
        {
            public readonly string Text;
            public readonly Func<bool> IsMet;
            public readonly Action Fix;

            public Requirement(string text, Func<bool> isMet, Action fix) => (Text, IsMet, Fix) = (text, isMet, fix);
        }

        public static readonly IReadOnlyList<Requirement> Requirements = new[]
        {
            // GameActivity's player needs an activity; only the other one can run in a service
            new Requirement("Application Entry Point is Activity only",
                () => PlayerSettings.Android.applicationEntry == AndroidApplicationEntry.Activity,
                () => PlayerSettings.Android.applicationEntry = AndroidApplicationEntry.Activity),
            new Requirement($"Minimum API Level is {MinSdk} or higher",
                () => (int)PlayerSettings.Android.minSdkVersion >= MinSdk,
                () => PlayerSettings.Android.minSdkVersion = (AndroidSdkVersions)MinSdk),
            new Requirement("Scripting Backend is IL2CPP",
                () => PlayerSettings.GetScriptingBackend(NamedBuildTarget.Android) == ScriptingImplementation.IL2CPP,
                () => PlayerSettings.SetScriptingBackend(NamedBuildTarget.Android, ScriptingImplementation.IL2CPP)),
            new Requirement("Target Architectures include ARM64",
                () => (PlayerSettings.Android.targetArchitectures & AndroidArchitecture.ARM64) != 0,
                () => PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64),
            // The app's window is inside the host's, so it is never the focused one
            new Requirement("Run In Background is on",
                () => PlayerSettings.runInBackground,
                () => PlayerSettings.runInBackground = true),
        };

        public static IEnumerable<Requirement> Missing => Requirements.Where(r => !r.IsMet());

        public static void FixAll()
        {
            foreach (var requirement in Missing.ToList()) requirement.Fix();
            AssetDatabase.SaveAssets();
        }
    }

    static class PuckPhoneSettingsPage
    {
        const string Path = "Project/PuckPhone";

        [MenuItem("Window/PuckPhone Settings")]
        static void Open() => SettingsService.OpenProjectSettings(Path);

        [SettingsProvider]
        static SettingsProvider Create() => new(Path, SettingsScope.Project)
        {
            keywords = new[] { "PuckPhone", "AURA", "puck" },
            guiHandler = _ => Draw()
        };

        static void Draw()
        {
            EditorGUILayout.LabelField("The app on the puck", EditorStyles.boldLabel);
            var settings = PuckPhoneSettings.instance;
            settings.hideFlags &= ~HideFlags.NotEditable;
            var edited = new SerializedObject(settings);
            foreach (var name in new[] { "label", "spaceScreen", "coverScreen", "pointer", "openOnPuck" })
                EditorGUILayout.PropertyField(edited.FindProperty(name));
            if (edited.ApplyModifiedProperties()) settings.Save();

            EditorGUILayout.Space();
            EditorGUILayout.LabelField("Android settings a PuckPhone app needs", EditorStyles.boldLabel);
            foreach (var requirement in PuckPhoneSetup.Requirements)
                EditorGUILayout.LabelField((requirement.IsMet() ? "✓  " : "✗  ") + requirement.Text);
            using (new EditorGUI.DisabledScope(!PuckPhoneSetup.Missing.Any()))
                if (GUILayout.Button("Fix All", GUILayout.Width(120))) PuckPhoneSetup.FixAll();
        }
    }
}
