using System;
using System.Linq;
using System.Xml.Linq;
using NUnit.Framework;
using PuckPhone.Editor;
using UnityEngine;

namespace PuckPhone.Tests
{
    public sealed class PuckPhoneTests
    {
        const float ScreenHeight = 1220f, None = float.NaN;
        static readonly XNamespace Android = "http://schemas.android.com/apk/res/android";

        [Test]
        public void GravityOfAFlatPuckPointsIntoTheScreen()
        {
            PuckPhoneApp.Read(new[] { 0f, 0f, -9.81f, 0f, 0f, None, None, None }, ScreenHeight);
            Assert.That(PuckPhoneApp.Gravity, Is.EqualTo(new Vector3(0, 0, 9.81f)));
        }

        [Test]
        public void GravityOfAnUprightPuckPointsDownTheScreen()
        {
            PuckPhoneApp.Read(new[] { 0f, 9.81f, 0f, 0f, 0f, None, None, None }, ScreenHeight);
            Assert.That(PuckPhoneApp.Gravity, Is.EqualTo(new Vector3(0, -9.81f, 0)));
        }

        [Test]
        public void ShownScreensCoverAndHoverAreRead()
        {
            PuckPhoneApp.Read(new[] { 0f, 0f, 0f, 1f, 0f, 90f, 100f, 200f }, ScreenHeight);
            Assert.That(PuckPhoneApp.IsSpaceShown, Is.True);
            Assert.That(PuckPhoneApp.IsCoverShown, Is.False);
            Assert.That(PuckPhoneApp.CoverOpeningDeg, Is.EqualTo(90f));
            Assert.That(PuckPhoneApp.Hover, Is.EqualTo(new Vector2(100, 1020)));
        }

        [Test]
        public void WhatTheHostHasNotToldIsNull()
        {
            PuckPhoneApp.Read(new[] { 0f, 0f, 0f, 0f, 0f, None, None, None }, ScreenHeight);
            Assert.That(PuckPhoneApp.CoverOpeningDeg, Is.Null);
            Assert.That(PuckPhoneApp.Hover, Is.Null);
        }

        [Test]
        public void AStateOfAnotherVersionIsRefused() =>
            Assert.Throws<ArgumentException>(() => PuckPhoneApp.Read(new float[4], ScreenHeight));

        [Test]
        public void ModelBytesKeepTheirBits() =>
            Assert.That(PuckPhoneApp.ToJava(new byte[] { 0, 127, 128, 255 }), Is.EqualTo(new sbyte[] { 0, 127, -128, -1 }));

        [Test]
        public void AModelTooLargeOrEmptyIsRefused()
        {
            Assert.Throws<ArgumentException>(() => PuckPhoneApp.ToJava(new byte[PuckPhoneApp.MaxModelBytes + 1]));
            Assert.Throws<ArgumentException>(() => PuckPhoneApp.ToJava(Array.Empty<byte>()));
        }

        [Test]
        public void TheServiceIsDeclaredOnceWithTheLatestSettings()
        {
            var application = new XElement("application");
            PuckPhoneManifest.SetService(application, "old", new Vector2Int(1280, 720), Vector2Int.zero, PointerStyle.None);
            PuckPhoneManifest.SetService(application, "new", Vector2Int.zero, new Vector2Int(600, 1300), PointerStyle.App);
            var service = application.Elements("service").Single();
            Assert.That((string)service.Attribute(Android + "label"), Is.EqualTo("new"));
            Assert.That(service.Elements("meta-data").Select(m => (string)m.Attribute(Android + "value")), Is.EqualTo(new[] { "600x1300", "hover" }));
        }

        [Test]
        public void ThePlainAppHasNoMetaData()
        {
            var application = new XElement("application");
            PuckPhoneManifest.SetService(application, "plain", Vector2Int.zero, Vector2Int.zero, PointerStyle.Ring);
            Assert.That(application.Descendants("meta-data"), Is.Empty);
        }
    }
}
