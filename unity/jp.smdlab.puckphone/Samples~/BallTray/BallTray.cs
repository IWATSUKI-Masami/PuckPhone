using System.Collections.Generic;
using PuckPhone;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.InputSystem;
using UnityEngine.InputSystem.Controls;
using UnityEngine.UI;

/// <summary>
/// Balls roll in a tray as the puck tilts; a touch drops another one. The same tray is shown large in space, and the
/// folio case's opening angle on its cover. The buttons fly the space screen out and show a 3D model.
/// </summary>
public sealed class BallTray : MonoBehaviour
{
    const int MaxBalls = 30;
    const float LogEverySeconds = 2f;
    const string HouseKey = "house";
    const float HouseSizeM = 0.25f;

    [SerializeField] Camera puckCamera;
    [SerializeField] Camera spaceCamera;
    [SerializeField] Camera coverCamera;
    [SerializeField] Rigidbody ballPrefab;
    [SerializeField] Text spaceText;
    [SerializeField] Text coverText;
    [SerializeField] Button popOutButton;
    [SerializeField] Button houseButton;
    [SerializeField] TextAsset house;
    [SerializeField] float dropHeight = 0.5f;

    int balls;
    int frames;
    float logAt;
    bool isHouseShown;

    void Start()
    {
        Application.targetFrameRate = 72;
        popOutButton.onClick.AddListener(PuckPhoneApp.PopOut);
        houseButton.onClick.AddListener(ToggleHouse);
        Drop(Vector3.zero);
        Debug.Log($"tray: started, screen {Screen.width}x{Screen.height}, {SystemInfo.graphicsDeviceType}");
    }

    void Update()
    {
        if (PuckPhoneApp.Gravity != Vector3.zero) Physics.gravity = PuckPhoneApp.Gravity;
        spaceCamera.enabled = PuckPhoneApp.IsSpaceShown || Application.isEditor;
        coverCamera.enabled = PuckPhoneApp.IsCoverShown || Application.isEditor;
        coverText.text = PuckPhoneApp.CoverOpeningDeg is { } opening ? $"{opening:0}°" : "—";
        if (Touchscreen.current != null)
            foreach (TouchControl touch in Touchscreen.current.touches)
                if (touch.press.wasPressedThisFrame) DropAt(touch.position.ReadValue());
        if (Application.isEditor && Mouse.current != null && Mouse.current.leftButton.wasPressedThisFrame)
            DropAt(Mouse.current.position.ReadValue());
        LogRate();
    }

    void ToggleHouse()
    {
        isHouseShown = !isHouseShown;
        if (isHouseShown) PuckPhoneApp.ShowModel(HouseKey, house.bytes, ModelPlace.Space, HouseSizeM);
        else PuckPhoneApp.HideModel();
    }

    /// <summary>Whether a button is there: asked by place, as the event system has not seen this frame's touch yet.</summary>
    static bool IsOnButton(Vector2 screen)
    {
        var hits = new List<RaycastResult>();
        EventSystem.current.RaycastAll(new PointerEventData(EventSystem.current) { position = screen }, hits);
        return hits.Count > 0;
    }

    void DropAt(Vector2 screen)
    {
        if (IsOnButton(screen)) return;
        var ray = puckCamera.ScreenPointToRay(screen);
        Debug.Log($"tray: touch at {screen}");
        if (new Plane(Vector3.back, Vector3.zero).Raycast(ray, out var distance)) Drop(ray.GetPoint(distance));
    }

    void Drop(Vector3 at)
    {
        if (balls >= MaxBalls) return;
        var ball = Instantiate(ballPrefab, at + Vector3.back * dropHeight, Quaternion.identity);
        ball.GetComponent<Renderer>().material.color = Color.HSVToRGB(balls * 0.13f % 1f, 0.7f, 1f);
        balls++;
        spaceText.text = $"Unity on PuckPhone   {balls} ball{(balls == 1 ? "" : "s")}";
    }

    void LogRate()
    {
        frames++;
        if (Time.unscaledTime < logAt) return;
        Debug.Log($"tray: {frames / LogEverySeconds:0} fps, gravity {PuckPhoneApp.Gravity}, space {PuckPhoneApp.IsSpaceShown}, cover {PuckPhoneApp.IsCoverShown} {PuckPhoneApp.CoverOpeningDeg:0}, displays {Display.displays.Length}");
        frames = 0;
        logAt = Time.unscaledTime + LogEverySeconds;
    }
}
