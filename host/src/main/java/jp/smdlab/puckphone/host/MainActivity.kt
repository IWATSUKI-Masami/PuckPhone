package jp.smdlab.puckphone.host

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.math.FloatSize2d
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.ActivityPanelEntity
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.scene
import jp.smdlab.puckphone.host.PuckPhoneProtocol as P
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * Spike for PuckPhone on XREAL AURA. Checks, on the device:
 *  1. the puck's trackpad reaches the app as absolute multi-touch under pointer capture,
 *  2. a spatial panel can be placed and moved every frame in full space,
 *  3. another app's UI (SurfaceControlViewHost) can be shown in that panel and get touches,
 *  4. whether ActivityPanelEntity can show another app's activity inside our full space.
 */
class MainActivity : ComponentActivity() {

    private lateinit var logView: TextView
    private lateinit var phone: PhoneScreenView
    private var session: Session? = null
    private var phonePanel: PanelEntity? = null
    private var spacePanel: PanelEntity? = null
    private lateinit var spaceScreen: SpaceScreenView
    private var coverPanel: PanelEntity? = null
    private lateinit var coverScreen: SpaceScreenView
    /** The folio cover's screen size in px, while the app chosen has one. */
    private var coverSize: Pair<Int, Int>? = null
    private val fold = Folio.Dial()
    private var lastFoldNanos = 0L
    private var sentOpeningDeg = Float.NaN
    private var embeddedPanel: ActivityPanelEntity? = null
    /** Test 2 of the device test (the panel moved every frame); off, as the pointer now presses on the puck screen. */
    private var swaying = false
    /** Where the puck screen and the space screen stand; the user can move both by grabbing them. */
    private var phoneHome = PHONE_HOME
    private var spaceHome = SPACE_HOME
    private val startNanos = System.nanoTime()
    private val appLink by lazy { PhoneAppConnection(this, ::log, ::showSpaceScreen, ::onAppRequest, ::showCoverScreen) }
    private var stage: ModelStage? = null
    /** When the space screen's fly-out from the puck started, or null when it is in place. */
    private var popOutStartNanos: Long? = null
    private val tilt by lazy { PuckTilt(this, appLink::sendGravity, ::log) }
    /** The real puck, tracked by its film: the puck screen lies on it while it is seen. */
    private val follower by lazy { PuckFollower(this, ::log) }
    /** Whether the puck screen follows the real puck (the "Follow puck" button). */
    private var following = true
    /** When the hand tracking last saw a fingertip over the puck's face (uptime). */
    private var fingerSeenMs = Long.MIN_VALUE / 2
    private var thumbSeenMs = Long.MIN_VALUE / 2
    private var fingerLogMs = Long.MIN_VALUE / 2
    private val fingerPress = FingerCursor.Press()
    private val fingerStroke = FingerStroke()
    /** When Clear align was first pressed (uptime): a second press soon after clears. */
    private var clearAskedMs = Long.MIN_VALUE / 2
    /** The pad is captured by this window for the aligning guide (taken again whenever it is lost meanwhile). */
    private var capturingForGuide = false
    /** The guide in the main window while aligning by finger. */
    private lateinit var alignGuide: TouchGuideView
    private val fingertips by lazy { Fingertips(this, ::log) }
    private val manualAlign by lazy { ManualAlign(this, follower, { fingerAlign.isRunning }, ::log) }
    private val fingerAlign by lazy { FingerAlign(this, follower, fingertips, ::showAlignGuide, ::log, ::recalibrate) }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            fingerAlign.onFrame()
            placePhonePanel(frameTimeNanos)
            pointFingerCursor()
            flySpacePanel(frameTimeNanos)
            foldCover(frameTimeNanos)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        phone = PhoneScreenView(this, PHONE_WIDTH_PX, PHONE_HEIGHT_PX, appLink, ::log)
        phone.onGuideFelt = { timeMs -> fingerAlign.onPadFelt(timeMs) }
        spaceScreen = SpaceScreenView(this, appLink)
        coverScreen = SpaceScreenView(this, appLink, P.ROLE_COVER)
        setContentView(buildControls())
        lifecycleScope.launch { startSession() }
        val missing = (FOLLOW_PERMISSIONS + FingerAlign.HAND_TRACKING).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), FOLLOW_REQUEST)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != FOLLOW_REQUEST) return
        permissions.zip(grantResults.toTypedArray()).filter { it.second != PackageManager.PERMISSION_GRANTED }
            .forEach { log("許可されなかった：${it.first}（adb shell pm grant jp.smdlab.puckphone.host ${it.first}）") }
        startFollowing()
    }

    /** The tracking reads the calibration again (aligning by finger saved or cleared one). */
    private fun recalibrate() {
        if (!follower.isRunning) return follower.forgetCalibration()
        follower.stop()
        follower.forgetCalibration()
        startFollowing()
    }

    /** Starts following the real puck, when on and everything it needs is there. */
    private fun startFollowing() {
        val s = session ?: return
        if (!following || (follower.isRunning && fingertips.isRunning)) return
        // Only while in front: a start from a late session or a permission answer would keep the camera in the background
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            return log("追跡：まだ前面にない（${lifecycle.currentState}）ので、前面に来たら始める")
        }
        val missing = FOLLOW_PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) return log("追跡：許可が無いので始めない：$missing")
        if (!follower.isRunning) follower.start(s)
        // The puck screen's cursor goes where the hand tracking sees the fingertip
        fingertips.start(s)
    }

    override fun onResume() {
        super.onResume()
        Choreographer.getInstance().postFrameCallback(frameCallback)
        tilt.start()
        // The lifecycle reads RESUMED only once onResume has returned
        window.decorView.post { startFollowing() }
    }

    /** The pad's scrolls and presses landing on the main window go to the puck screen while the finger is on it. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        phone.takePadFromElsewhere(event) || super.dispatchGenericMotionEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        phone.takePadFromElsewhere(event) || super.dispatchTouchEvent(event)

    override fun onPause() {
        fingerAlign.stop()
        follower.stop()
        fingertips.stop()
        tilt.stop()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        super.onPause()
    }

    override fun onDestroy() {
        stage?.close()
        appLink.disconnect()
        super.onDestroy()
    }

    private suspend fun startSession() {
        val result = Session.create(context = this, lifecycleOwner = this)
        if (result !is SessionCreateSuccess) {
            log("Session.create failed: $result")
            return
        }
        val s = result.session
        session = s
        log("session ok, capabilities=${s.scene.spatialCapabilities.joinToString()}")
        s.scene.requestFullSpace()
        phonePanel = PanelEntity.create(
            session = s,
            view = phone,
            // In pixels, as its view is laid out: a size in metres let the system choose fewer pixels and crop it
            pixelDimensions = IntSize2d(PHONE_WIDTH_PX, PHONE_HEIGHT_PX),
            name = "phone",
            pose = Pose(phoneHome),
            parent = s.scene.activitySpace,
        )
        log("phone panel created")
        spacePanel = PanelEntity.create(
            session = s,
            view = spaceScreen,
            pixelDimensions = IntSize2d(SPACE_DEFAULT_PX.first, SPACE_DEFAULT_PX.second),
            name = "space",
            pose = Pose(spaceHome),
            parent = s.scene.activitySpace,
        ).also { it.setEnabled(false) }
        // The folio cover hangs from the puck screen, so it follows it
        coverPanel = PanelEntity.create(
            session = s,
            view = coverScreen,
            pixelDimensions = IntSize2d(COVER_DEFAULT_PX.first, COVER_DEFAULT_PX.second),
            name = "cover",
            pose = Pose(),
            parent = checkNotNull(phonePanel),
        ).also { it.setEnabled(false) }
        makeMovable(s)
        placeBesideMainWindow(s)
        lifecycleScope.launch {
            kotlinx.coroutines.delay(POSE_LOG_DELAY_MS)
            placeBesideMainWindow(s) // again: the system scales the main window up only after it is shown
            logPoses(s)
        }
        stage = ModelStage(s, lifecycleScope, checkNotNull(phonePanel), s.scene.activitySpace, SPACE_HOME, ::log)
        appLink.connect()
        startFollowing()
    }

    /** The app chosen has a space screen of this size in px (null: none): show it in space, or hide the panel. */
    private fun showSpaceScreen(size: Pair<Int, Int>?) {
        // A new app was chosen: the last one's models and fly-out are done
        stage?.forget()
        popOutStartNanos = null
        val panel = spacePanel ?: return log("space: no panel yet")
        panel.setPose(Pose(spaceHome))
        panel.setScale(1f)
        if (size == null) {
            panel.setEnabled(false)
            return
        }
        val (w, h) = size
        // Metres first, then pixels: setting the size may choose the pixels again, and too few crop the app's screen
        panel.size = FloatSize2d(w / SPACE_PX_PER_M, h / SPACE_PX_PER_M)
        panel.sizeInPixels = IntSize2d(w, h)
        panel.setEnabled(true)
        log("space: ${w}x$h px, %.2f x %.2f m".format(w / SPACE_PX_PER_M, h / SPACE_PX_PER_M))
        spaceScreen.attachIfReady()
    }

    /** The app chosen has a folio cover screen of this size in px (null: none). */
    private fun showCoverScreen(size: Pair<Int, Int>?) {
        coverSize = size
        val panel = coverPanel ?: return
        if (size == null) {
            panel.setEnabled(false)
            return
        }
        val (w, h) = size
        // At the puck screen's scale as the system shows it, so the open book's two pages match
        val metresPerPx = (phonePanel?.size?.width ?: PHONE_WIDTH_M) / PHONE_WIDTH_PX
        panel.size = FloatSize2d(w * metresPerPx, h * metresPerPx)
        panel.sizeInPixels = IntSize2d(w, h)
        log("cover: ${w}x$h px, %.2f x %.2f m".format(panel.size.width, panel.size.height))
        sentOpeningDeg = Float.NaN // tell the new app
        placeCover()
        coverScreen.attachIfReady()
    }

    /**
     * Lays the puck screen on the real puck, at the size of its face, while the camera sees the puck;
     * false when it does not (the screen then stands beside the window).
     */
    private fun placeOnPuck(panel: PanelEntity): Boolean {
        val s = session ?: return false
        val onPuck = follower.latest() ?: return false
        panel.setPose(s.activityPoseOf(onPuck.panelToWorld))
        // AURA sizes a panel by its pixels (about 2550 px/m): scaled down to the face's width
        val shown = panel.size.width
        if (shown > 0f) panel.setScale(onPuck.faceWidthM / shown)
        return true
    }

    /**
     * The puck screen's cursor where the hand tracking sees a fingertip over the puck's face (the trackpad moves its
     * pointer only by how far the finger slides); none while aligning or with no fingertip near the face.
     */
    private fun pointFingerCursor() {
        val onPuck = follower.latest()
        val at = if (onPuck == null || !following || alignGuide.guide != null) null else {
            val worldToHead = onPuck.headToWorld.inverse()
            val hands = fingertips.handsInWorld().mapNotNull { h -> h.tip?.let { worldToHead.apply(it) to h.palm?.let(worldToHead::apply) } }
            FingerCursor.onFaceOfHands(hands, onPuck.faceToHead)
        }
        pointThumb(onPuck)
        val now = SystemClock.uptimeMillis()
        logFingerCursor(now, onPuck, at)
        if (at != null) {
            fingerSeenMs = now
            phone.fingerCursor = FingerCursor.toPx(at, PHONE_WIDTH_PX, PHONE_HEIGHT_PX)
        } else if (now - fingerSeenMs > FINGER_KEPT_MS || alignGuide.guide != null) {
            // A frame or two without the fingertip (hidden by the hand) keeps the cursor where it was
            phone.fingerCursor = null
        }
        // After the cursor: the tap goes where the finger is now
        val cursor = phone.fingerCursor
        val strokes = when {
            // The finger lost for good (or aligning): whatever it pressed lifts
            cursor == null && fingerPress.isDown -> fingerPress.reset().let { fingerStroke.release() }
            fingerPress.update(at?.aboveMm) -> if (fingerPress.isDown && cursor != null) {
                fingerStroke.press(now, cursor.first, cursor.second)
            } else fingerStroke.release()
            fingerPress.isDown -> fingerStroke.frame(now, cursor?.first, cursor?.second)
            else -> emptyList()
        }
        strokes.forEach(phone::fingerStroke)
    }

    /** Where the pad's click goes when no fingertip points: the holding hands' thumb pressing deepest. */
    private fun pointThumb(onPuck: PuckFollower.OnPuck?) {
        val thumb = if (onPuck == null || !following || alignGuide.guide != null) null else {
            val worldToHead = onPuck.headToWorld.inverse()
            val thumbs = fingertips.handsInWorld().mapNotNull { h ->
                h.thumb?.let { worldToHead.apply(it) to h.palm?.let(worldToHead::apply) }
            }
            FingerCursor.pressingThumb(thumbs, onPuck.faceToHead)
        }
        val now = SystemClock.uptimeMillis()
        if (thumb != null) {
            thumbSeenMs = now
            phone.thumbAt = FingerCursor.toPx(thumb, PHONE_WIDTH_PX, PHONE_HEIGHT_PX)
        } else if (now - thumbSeenMs > FINGER_KEPT_MS || alignGuide.guide != null) {
            // As the fingertip: a frame or two without the thumbs keeps where they were
            phone.thumbAt = null
        }
    }

    /** Every 2 s while a hand is seen: where its fingertips are on the face, and whether the cursor is on. */
    private fun logFingerCursor(now: Long, onPuck: PuckFollower.OnPuck?, at: FingerCursor.OnFace?) {
        if (now - fingerLogMs < FINGER_LOG_MS || alignGuide.guide != null) return
        val tips = fingertips.inWorld()
        if (tips.isEmpty()) return
        fingerLogMs = now
        if (onPuck == null) return log("指のカーソル：手は見えるが、パックが見えない")
        val worldToHead = onPuck.headToWorld.inverse()
        fun onFace(p: DoubleArray) = FingerCursor.onFaceAll(listOf(worldToHead.apply(p)), onPuck.faceToHead).single()
        val all = fingertips.handsInWorld().joinToString { h ->
            val tipAt = h.tip?.let(::onFace) ?: return@joinToString "人差し指 -" + (h.thumb?.let(::onFace)?.let { " 親指 x %.0f y %.0f 高さ %.0f".format(it.xMm, it.yMm, it.aboveMm) } ?: "")
            val palmAbove = h.palm?.let { FingerCursor.onFaceAll(listOf(worldToHead.apply(it)), onPuck.faceToHead, 0.0).single().aboveMm }
            val thumb = h.thumb?.let(::onFace)?.let { " 親指 x %.0f y %.0f 高さ %.0f".format(it.xMm, it.yMm, it.aboveMm) } ?: ""
            "x %.0f y %.0f 高さ %.0f 手のひら %s%s".format(tipAt.xMm, tipAt.yMm, tipAt.aboveMm, palmAbove?.let { "%.0f".format(it) } ?: "-", thumb)
        }
        log("指のカーソル：${if (at != null) "出す" else "出さない"}（指先 mm：$all）")
    }

    /** Opens or closes the cover toward the dial's stop, and tells the app how far it is open. */
    private fun foldCover(frameTimeNanos: Long) {
        val seconds = if (lastFoldNanos == 0L) 0f else (frameTimeNanos - lastFoldNanos) / 1e9f
        lastFoldNanos = frameTimeNanos
        if (fold.advance(seconds) || sentOpeningDeg.isNaN()) placeCover()
    }

    private fun placeCover() {
        val opening = fold.openingDeg
        val panel = coverPanel
        val phone = phonePanel
        if (panel != null && phone != null && coverSize != null) {
            // The panels' real widths: the system may show them larger than asked, and the hinge must stay on the edge
            val puckWidth = phone.size.width
            val gap = HINGE_GAP_M * puckWidth / PHONE_WIDTH_M
            val pose = Folio.coverPose(opening, puckWidth, panel.size.width, gap)
            val q = pose.rotation()
            panel.setPose(Pose(Vector3(pose.x, 0f, pose.z), Quaternion(q[0], q[1], q[2], q[3])))
            panel.setEnabled(opening >= Folio.SHOWN_FROM_DEG)
        }
        // About a dozen messages a second while it moves (the app redraws only when the posture changes), and the last angle exactly
        if (sentOpeningDeg.isNaN() || abs(opening - sentOpeningDeg) >= FOLD_SEND_STEP_DEG || opening == fold.targetDeg) {
            if (opening != sentOpeningDeg) appLink.sendFold(opening)
            sentOpeningDeg = opening
        }
    }

    private fun onAppRequest(request: HostRequest) {
        when (request) {
            HostRequest.PopOut -> popOut()
            is HostRequest.ShowModel -> stage?.show(request.key, request.glb, request.where, request.sizeM)
                ?: log("model: no session yet")
            HostRequest.HideModel -> stage?.hide()
        }
    }

    /** The space screen flies out of the puck screen to its place, growing as it goes. */
    private fun popOut() {
        val panel = spacePanel ?: return
        if (!panel.isEnabled()) return log("pop out: the app has no space screen")
        popOutStartNanos = System.nanoTime()
    }

    private fun flySpacePanel(frameTimeNanos: Long) {
        val start = popOutStartNanos ?: return
        val panel = spacePanel ?: return
        val from = phonePanel?.getPose()?.translation ?: spaceHome
        val t = ((frameTimeNanos - start) / 1e9f / POP_OUT_SECONDS).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t) * (1f - t) // fast out of the puck, settling into place
        panel.setPose(Pose(from + (spaceHome - from) * eased))
        panel.setScale(POP_OUT_START_SCALE + (1f - POP_OUT_START_SCALE) * eased)
        if (t >= 1f) popOutStartNanos = null
    }

    /** Test 2: move the panel a little every frame (later: follow the tracked puck). */
    private fun placePhonePanel(frameTimeNanos: Long) {
        val panel = phonePanel ?: return
        if (following && placeOnPuck(panel)) return
        if (panel.getScale() != 1f) panel.setScale(1f)
        val t = (frameTimeNanos - startNanos) / 1e9f
        val dx = if (swaying) SWAY_M * sin(t) else 0f
        // With a folio cover, held turned so the eyes look into the open book
        val turn = if (coverSize != null) Folio.turnAboutY(Folio.holdTurnDeg(fold.openingDeg)) else floatArrayOf(0f, 0f, 0f, 1f)
        panel.setPose(Pose(Vector3(phoneHome.x + dx, phoneHome.y, phoneHome.z), Quaternion(turn[0], turn[1], turn[2], turn[3])))
    }

    /**
     * Lets the user grab the panels and move them. The main window moves as the system moves it; the puck screen and
     * the space screen are placed by this activity every frame, so their moves only change where they stand.
     */
    private fun makeMovable(s: Session) {
        val main = s.scene.mainPanelEntity
        log("main window movable: ${main.addComponent(MovableComponent.createSystemMovable(s))}")
        // Not the puck screen: a press on it is a touch for the app, and it will follow the tracked puck
        spacePanel?.let { panel ->
            panel.addComponent(MovableComponent.createCustomMovable(s, false, mainExecutor, homeMover { spaceHome = it; panel.setPose(Pose(it)) }))
        }
    }

    /**
     * Puts the puck screen left of the main window, clear of it: the main window is shown larger in a managed full
     * space, and a puck screen in front of it hid its buttons.
     */
    private fun placeBesideMainWindow(s: Session) {
        val main = s.scene.mainPanelEntity
        val phone = phonePanel ?: return
        val mainWidth = main.size.width * main.getScale(Space.ACTIVITY)
        val phoneSize = phone.size
        phoneHome = Vector3(-(mainWidth + phoneSize.width) / 2f - BESIDE_GAP_M, PHONE_HOME.y, PHONE_HOME.z)
        log("main window %.2f m wide; puck screen %.2f x %.2f m at x %.2f".format(mainWidth, phoneSize.width, phoneSize.height, phoneHome.x))
    }

    /** Where each panel is, in the activity space and in the real world, to find panels that are out of sight. */
    private fun logPoses(s: Session) {
        fun Entity.where(name: String) {
            val a = getPose(Space.ACTIVITY).translation
            val w = getPose(Space.REAL_WORLD).translation
            log("pose $name: activity %.2f %.2f %.2f / world %.2f %.2f %.2f / scale %.2f enabled=${isEnabled()}"
                .format(a.x, a.y, a.z, w.x, w.y, w.z, getScale(Space.ACTIVITY)))
        }
        runCatching {
            s.scene.mainPanelEntity.where("main")
            phonePanel?.where("phone")
            spacePanel?.where("space")
            coverPanel?.where("cover")
            s.scene.activitySpace.where("activitySpace")
        }.onFailure { log("pose: ${it.message}") }
    }

    private fun homeMover(moveTo: (Vector3) -> Unit) = object : EntityMoveListener {
        override fun onMoveUpdate(entity: Entity, currentInputRay: Ray, currentPose: Pose, currentScale: Float) =
            moveTo(currentPose.translation)

        override fun onMoveEnd(entity: Entity, finalInputRay: Ray, finalPose: Pose, finalScale: Float, updatedParent: Entity?) {
            moveTo(finalPose.translation)
            log("moved ${entity.javaClass.simpleName} to %.2f %.2f %.2f".format(finalPose.translation.x, finalPose.translation.y, finalPose.translation.z))
        }
    }

    /** Test 4: another app's activity in a panel of our own full space. */
    private fun embedClock() {
        val s = session ?: return log("no session yet")
        val canEmbed = SpatialCapability.EMBED_ACTIVITY in s.scene.spatialCapabilities
        log("EMBED_ACTIVITY capability: $canEmbed")
        runCatching {
            embeddedPanel?.parent = null
            val panel = ActivityPanelEntity.create(
                session = s,
                pixelDimensions = IntSize2d(900, 700),
                name = "embedded",
                pose = Pose(Vector3(0.45f, 0f, -0.9f)),
                parent = s.scene.activitySpace,
            )
            panel.startActivity(clockIntent())
            embeddedPanel = panel
            log("ActivityPanelEntity.startActivity(clock) called")
        }.onFailure { log("embed failed: $it") }
    }

    /** Test 1, fallback: take the capture with the main panel's window and draw on the phone. */
    private fun captureFromMainWindow() {
        val decor = window.decorView
        // Captured events go to the focused view first: the decor, so they reach its listener
        decor.isFocusable = true
        decor.requestFocus()
        decor.setOnCapturedPointerListener { _, event -> phone.onTrackpad(event) }
        log("main: hasWindowFocus=${decor.hasWindowFocus()} → requestPointerCapture")
        decor.requestPointerCapture()
    }

    override fun onPointerCaptureChanged(hasCapture: Boolean) {
        log("main: pointer capture = $hasCapture")
        // Lost while aligning (the focus went elsewhere): taken again when the window has the focus back
        if (!hasCapture && capturingForGuide && window.decorView.hasWindowFocus()) captureFromMainWindow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && capturingForGuide && !window.decorView.hasPointerCapture()) captureFromMainWindow()
    }

    private fun clockIntent() = Intent(Intent.ACTION_MAIN).apply {
        setClassName("com.google.android.deskclock", "com.android.deskclock.DeskClock")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun buildControls(): LinearLayout {
        logView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.BLACK)
        }
        fun button(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("Capture (phone)") { phone.startCapture() })
            addView(button("Capture (main)") { captureFromMainWindow() })
            addView(button("Release") {
                phone.stopCapture()
                window.decorView.releasePointerCapture()
            })
            addView(button("Sway") { swaying = !swaying })
            addView(button("Embed clock") { embedClock() })
            addView(button("Launch clock") { startActivity(clockIntent()) })
        }
        val appButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("Next app") { phone.resetPointer(); appLink.switchToNext() })
            addView(button("Fold") { log("fold: to %.0f°".format(fold.next())) })
            addView(button("Follow puck") {
                following = !following
                if (following) startFollowing() else { fingerAlign.stop(); follower.stop(); fingertips.stop() }
                log("follow puck: $following")
            })
            addView(button("Align by finger") { toggleFingerAlign() })
            addView(button("Pad map") { togglePadMap() })
            addView(button("Clear align") {
                // Twice within a few seconds: the pad's pointer, moved far by the pad, may click it unmeant
                val now = SystemClock.uptimeMillis()
                if (now - clearAskedMs > CLEAR_AGAIN_MS) {
                    clearAskedMs = now
                    return@button log("指で合わせた結果を消すなら、${CLEAR_AGAIN_MS / 1000} 秒以内にもう一度押す")
                }
                clearAskedMs = Long.MIN_VALUE / 2
                fingerAlign.stop()
                FingerAlign.saveFit(this@MainActivity, CameraCalibration.isGenericStart(this@MainActivity), null)
                log("指で合わせた結果を消した")
                recalibrate()
            })
        }
        alignGuide = TouchGuideView(this, detailed = true).apply { visibility = View.GONE }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setBackgroundColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            addView(TextView(context).apply { text = "PuckPhone spike"; textSize = 20f; setTextColor(Color.BLACK) })
            addView(buttons)
            addView(appButtons)
            addView(manualAlign.buttons())
            addView(alignGuide, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ALIGN_GUIDE_HEIGHT_PX))
            addView(ScrollView(context).apply { addView(logView) })
        }
    }

    private fun toggleFingerAlign() {
        if (fingerAlign.isRunning) return fingerAlign.stop()
        val s = session ?: return log("指で合わせる：セッションがまだ無い")
        if (!following) return log("指で合わせる：Follow puck をオンにする")
        fingerAlign.start(s)
    }

    /**
     * Shows the puck screen black, the film's crosses seen through it, with the pad's pointer on top and nothing
     * taken: where the pointer lands as each cross is touched shows how the pad maps onto the screen.
     */
    private fun togglePadMap() {
        if (fingerAlign.isRunning) return log("パッドの確認：指で合わせているあいだはできない")
        if (alignGuide.guide != null) {
            showAlignGuide(null)
            return log("パッドの確認：やめた")
        }
        val targets = PuckFilm.TOUCH_POINT_IDS.mapNotNull { PuckFilm.centre(it) }
        showAlignGuide(TouchGuideView.Guide(targets, next = targets.size, note = "十字を順に触って、白い印の位置を見る", probing = true))
        log("パッドの確認：十字 1〜5 を順に触る。もう一度押すとやめる")
    }

    /** The aligning guide on the puck screen and in the main window; null hides both. */
    private fun showAlignGuide(g: TouchGuideView.Guide?) {
        // The pad's events reach the puck screen only while the system pointer is over it; captured by this window
        // (the focused one: the puck screen's own capture is refused), they come wherever the pointer went
        if ((g != null) != (alignGuide.guide != null)) {
            capturingForGuide = g != null
            if (g != null) captureFromMainWindow() else window.decorView.releasePointerCapture()
        }
        phone.showGuide(g)
        alignGuide.guide = g
        alignGuide.visibility = if (g == null) View.GONE else View.VISIBLE
    }

    fun log(message: String) {
        Log.i(TAG, message)
        runOnUiThread {
            val lines = (logView.text.toString().lines().takeLast(MAX_LOG_LINES - 1) + message)
            logView.text = lines.joinToString("\n")
        }
    }

    companion object {
        const val TAG = "PuckPhone"
        private const val MAX_LOG_LINES = 30
        private const val POSE_LOG_DELAY_MS = 3000L
        private val FOLLOW_PERMISSIONS = listOf(android.Manifest.permission.CAMERA, "android.permission.HEAD_TRACKING")
        private const val FOLLOW_REQUEST = 1
        private const val ALIGN_GUIDE_HEIGHT_PX = 560
        /** Between the main window and the puck screen beside it. */
        private const val BESIDE_GAP_M = 0.05f

        // The trackpad is about 58 x 131 mm; the spike shows it twice as large to be easy to see.
        /** The finger cursor stays this long after the fingertip is lost. */
        private const val FINGER_KEPT_MS = 300L
        private const val FINGER_LOG_MS = 2000L
        private const val CLEAR_AGAIN_MS = 3000L
        const val PHONE_WIDTH_PX = 540
        const val PHONE_HEIGHT_PX = 1220
        private const val PHONE_WIDTH_M = 0.116f
        private const val PHONE_HEIGHT_M = 0.262f
        // The main window stands at the activity space's origin, so the panels stand around it, not behind it:
        // the puck screen to its lower left and nearer the eyes, the space screen above it.
        private val PHONE_HOME = Vector3(-0.45f, -0.12f, 0.25f)

        // The folio cover: as large as the puck's back (about 63 x 138 mm), shown at the puck screen's scale
        private val COVER_DEFAULT_PX = 600 to 1300
        /** The hinge's gap left of the puck screen (the puck's thickness, at the screen's scale). */
        private const val HINGE_GAP_M = 0.012f
        /** The app hears of the opening angle at most every this many degrees while it moves. */
        private const val FOLD_SEND_STEP_DEG = 10f
        private const val SWAY_M = 0.08f

        // The space screen: above the main window, a little to the right of the puck screen
        private val SPACE_HOME = Vector3(0.1f, 0.5f, -0.1f)
        private val SPACE_DEFAULT_PX = 1280 to 720
        /** 1280 px wide is 0.8 m, about 40° at 1.1 m: inside AURA's field of view. */
        private const val SPACE_PX_PER_M = 1600f
        private const val POP_OUT_SECONDS = 0.6f
        /** About the puck screen's width over the space screen's. */
        private const val POP_OUT_START_SCALE = 0.15f
    }
}
