package jp.smdlab.puckphone.host

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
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
import androidx.xr.scenecore.SpatialPointerComponent
import androidx.xr.scenecore.SpatialPointerIcon
import androidx.xr.scenecore.ActivityPanelEntity
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.EntityMoveListener
import androidx.xr.scenecore.MovableComponent
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialCapability
import androidx.xr.scenecore.scene
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * The PuckPhone host on XREAL AURA. Also checks, on the device:
 *  1. the puck's trackpad reaches the app as absolute multi-touch under pointer capture,
 *  2. a spatial panel can be placed and moved every frame in full space,
 *  3. another app's UI (SurfaceControlViewHost) can be shown in that panel and get touches,
 *  4. whether ActivityPanelEntity can show another app's activity inside our full space.
 */
class MainActivity : ComponentActivity() {

    private lateinit var logView: TextView
    private lateinit var bar: ControlBar
    /** The buttons and the log for testing, hidden until asked for. */
    private lateinit var tools: View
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
    private var callJob: kotlinx.coroutines.Job? = null
    /** The space screen stands just above the tracked puck (else at [spaceHome], where "Space here" put it). */
    private var spaceOnPuck = true
    /** The space screen's scale where it stands: small over the puck, its own size elsewhere. */
    private var spaceScale = 1f
    /** Over the puck: the screen's turn about y, which follows the head's only past a dead band. */
    private var spaceTurnDeg = 0f
    /** The last tracking frame looked at for the cover (uptime), so each frame counts once. */
    private var lastCoverSeenMs = 0L
    private var sentOpeningDeg = Float.NaN
    private var embeddedPanel: ActivityPanelEntity? = null
    /** Test 2 of the device test (the panel moved every frame); off, as the pointer now presses on the puck screen. */
    private var swaying = false
    /** Where the puck screen and the space screen stand; the user can move both by grabbing them. */
    private var phoneHome = PHONE_HOME
    /** Where the puck screen is while the puck is followed: on it, or, the puck out of sight, before the eyes. */
    private val puckScreenPlace = PuckScreenPlace()
    /** Where the space screen stands: over the puck ([placeSpaceOnPuck]), moved by hand, or called to the eyes ([callSpaceToEyes]). */
    private var spaceHome = Pose(SPACE_HOME)
    private val startNanos = System.nanoTime()
    private val appLink by lazy { PhoneAppConnection(this, ::log, ::showSpaceScreen, ::onAppRequest, ::showCoverScreen, ::showAppName) }
    private var stage: ModelStage? = null
    private var puckScene: PuckScene? = null
    /** When the space screen's fly-out from the puck started, or null when it is in place. */
    private var popOutStartNanos: Long? = null
    private val tilt by lazy { PuckTilt(this, appLink::sendGravity, ::log) }
    /** The real puck, tracked by its film: the puck screen lies on it while it is seen. */
    private val follower by lazy { PuckFollower(this, ::log) }
    /** Whether the puck screen follows the real puck (the "Follow puck" button). */
    private var following = true
    /** When the hand tracking last saw a fingertip over the puck's face (uptime). */
    private var fingerSeenMs = Long.MIN_VALUE / 2
    private var fingerLogMs = Long.MIN_VALUE / 2
    private var fingerPress = pressFor(PuckFollower.Film.PATTERN)
    private val fingerStroke = FingerStroke()
    private val steadyCursor = SteadyCursor()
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
            placeSpaceOnPuck()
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
        listOf(spaceScreen, coverScreen).forEach { it.onPadHere = phone::takePadFromElsewhere }
        setContentView(buildMainWindow())
        if (savedInstanceState == null) openFrom(intent) else {
            // Made again (the system's settings changed): the intent may be of an app shown before
            bar.isSingle = savedInstanceState.getBoolean(STATE_IS_SINGLE)
            appLink.open(savedInstanceState.getString(STATE_APP))
        }
        lifecycleScope.launch { startSession() }
        askForPermissions()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_IS_SINGLE, bar.isSingle)
        outState.putString(STATE_APP, appLink.app)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFrom(intent)
    }

    /** Opened by an app's icon: that app alone. By PuckPhone's own: the apps in turn. */
    private fun openFrom(intent: Intent) {
        val asked = intent.takeIf { it.action == P.ACTION_OPEN }?.let { open ->
            // Any app may send this: a broken extra asks for nothing
            runCatching { open.getStringExtra(P.EXTRA_SERVICE)?.let(ComponentName::unflattenFromString) }
                .onFailure { log("open: unreadable request: $it") }
                .getOrNull()
        }
        log("open: ${asked?.flattenToShortString() ?: "PuckPhone"}")
        bar.isSingle = asked != null
        appLink.open(asked?.flattenToString())
    }

    private fun showAppName(name: String?) {
        // Asked for and not there: the way to the other apps
        if (name == null) bar.isSingle = false
        bar.showName(name ?: getString(R.string.no_app))
    }

    /** Ends PuckPhone and the app shown; the system goes back to the home space. */
    private fun closePuckPhone() {
        log("close")
        finishAndRemoveTask()
    }

    /** Asks for what following the film chosen needs and is not granted yet; false when there is nothing to ask. */
    private fun askForPermissions(): Boolean {
        val missing = (follower.film.permissions + FingerAlign.HAND_TRACKING).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), FOLLOW_REQUEST)
        return missing.isNotEmpty()
    }

    /** The other kind of film is on the puck now. */
    private fun switchFilm() {
        fingerAlign.stop()
        follower.stop()
        val film = follower.nextFilm()
        fingerStroke.release().forEach(phone::fingerStroke)
        fingerPress = pressFor(film)
        log("フィルム：${film.label}")
        if (!askForPermissions()) startFollowing() // else once they are answered
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Empty: another request was still open (its own answer comes too)
        if (requestCode != FOLLOW_REQUEST || permissions.isEmpty()) return
        permissions.zip(grantResults.toTypedArray()).filter { it.second != PackageManager.PERMISSION_GRANTED }
            .forEach { log("許可されなかった：${it.first}（adb shell pm grant jp.smdlab.puckphone.host ${it.first}）") }
        // The film may have been switched while the question was open: ask for the new one's, once
        val isForThisFilm = follower.film.permissions.all { it in permissions || checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (isForThisFilm) startFollowing() else askForPermissions()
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
        val missing = follower.film.permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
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
        // No frames come while paused: the app must not keep a finger down
        fingerPress.reset()
        fingerStroke.release()
        phone.fingerCursor = null
        phone.resetPointer()
        fingerAlign.stop()
        follower.stop()
        fingertips.stop()
        puckScreenPlace.reset()
        tilt.stop()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        super.onPause()
    }

    override fun onDestroy() {
        stage?.close()
        puckScene?.clear()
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
            pose = spaceHome,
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
        hidePointer(s)
        placeBesideMainWindow(s)
        lifecycleScope.launch {
            kotlinx.coroutines.delay(POSE_LOG_DELAY_MS)
            placeBesideMainWindow(s) // again: the system scales the main window up only after it is shown
            logPoses(s)
        }
        stage = ModelStage(s, lifecycleScope, checkNotNull(phonePanel), s.scene.activitySpace, ::spaceModelBase, ::log)
        puckScene = PuckScene(s, lifecycleScope, checkNotNull(phonePanel), PHONE_WIDTH_PX, PHONE_HEIGHT_PX, ::log)
        appLink.connect()
        startFollowing()
    }

    /** The app chosen has a space screen of this size in px (null: none): show it in space, or hide the panel. */
    private fun showSpaceScreen(size: Pair<Int, Int>?) {
        // A new app was chosen: the last one's models and fly-out are done
        stage?.forget()
        puckScene?.clear()
        popOutStartNanos = null
        val panel = spacePanel ?: return log("space: no panel yet")
        panel.setPose(spaceHome)
        panel.setScale(spaceScale)
        if (size == null) {
            panel.setEnabled(false)
            return
        }
        val (w, h) = size
        // Metres first, then pixels: setting the size may choose the pixels again, and too few crop the app's screen
        panel.size = FloatSize2d(w / SPACE_PX_PER_M, h / SPACE_PX_PER_M)
        panel.sizeInPixels = IntSize2d(w, h)
        // Over the puck the screen is shown at the width there, whatever its pixels (the puck not seen yet: there too)
        if (spaceOnPuck) {
            spaceScale = SpaceHome.ON_PUCK_WIDTH_M / panel.size.width.coerceAtLeast(MIN_PANEL_M)
            panel.setScale(spaceScale)
        }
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
     * Lays the puck screen on the real puck, at the size of its face, while the camera sees the puck, and else floats
     * it before the eyes ([PuckScreenPlace]); false when neither can be (it then stands beside the window).
     */
    private fun placeOnPuck(panel: PanelEntity): Boolean {
        val s = session ?: return false
        val onPuck = follower.latest()?.let { PuckScreenPlace.Shown(s.activityPoseOf(it.panelToWorld), it.faceWidthM) }
        val head = follower.headNow()?.let(s::activityPoseOf)
        val wasFloating = puckScreenPlace.isFloating
        val place = puckScreenPlace.next(SystemClock.uptimeMillis(), onPuck, head, bookTurn()) ?: return false
        if (puckScreenPlace.isFloating != wasFloating) log(if (wasFloating) "画面：パックの上に戻す" else "画面：パックが見えないので、目の前に浮かべる")
        // AURA sizes a panel by its pixels (about 2550 px/m): scaled down to the width wanted
        val width = panel.size.width
        if (!(width > 0f)) return false
        panel.setPose(place.pose)
        panel.setScale(place.widthM / width)
        if (panel.getAlpha() != place.alpha) panel.setAlpha(place.alpha)
        return true
    }

    /** With a folio cover, a screen off the puck is held turned so the eyes look into the open book. */
    private fun bookTurn(): Quaternion {
        if (coverSize == null) return Quaternion.Identity
        val turn = Folio.turnAboutY(Folio.holdTurnDeg(fold.openingDeg))
        return Quaternion(turn[0], turn[1], turn[2], turn[3])
    }

    /**
     * The puck screen's cursor where the hand tracking sees a fingertip over the puck's face (the trackpad moves its
     * pointer only by how far the finger slides); none while aligning or with no fingertip near the face.
     */
    private fun pointFingerCursor() {
        val onPuck = follower.latestForFinger()
        val at = if (onPuck == null || !following || alignGuide.guide != null) null else {
            val worldToHead = onPuck.headToWorld.inverse()
            val hands = fingertips.handsInWorld().map { (tip, palm) -> worldToHead.apply(tip) to palm?.let(worldToHead::apply) }
            FingerCursor.onFaceOfHands(hands, onPuck.faceToHead)
        }
        val now = SystemClock.uptimeMillis()
        logFingerCursor(now, onPuck, at)
        if (at != null) {
            fingerSeenMs = now
            val (x, y) = FingerCursor.toPx(at, PHONE_WIDTH_PX, PHONE_HEIGHT_PX)
            phone.fingerCursor = steadyCursor.next(now, x, y)
        } else if (now - fingerSeenMs > FINGER_KEPT_MS || alignGuide.guide != null) {
            // A frame or two without the fingertip (hidden by the hand) keeps the cursor where it was
            phone.fingerCursor = null
            steadyCursor.reset()
            // A finger that comes back is seen afresh (one pressing is lifted below)
            if (!fingerPress.isDown) fingerPress.reset()
        }
        // After the cursor: the tap goes where the finger is now
        val cursor = phone.fingerCursor
        val strokes = when {
            // The finger lost for good (or aligning): whatever it pressed lifts
            cursor == null && fingerPress.isDown -> fingerPress.reset().let { fingerStroke.release() }
            fingerPress.update(at?.aboveMm) -> {
                log("指先：${if (fingerPress.isDown) "押した" else "離した"}（高さ %.0f mm）".format(at?.aboveMm ?: Double.NaN))
                if (fingerPress.isDown && cursor != null) fingerStroke.press(now, cursor.first, cursor.second) else fingerStroke.release()
            }
            fingerPress.isDown -> fingerStroke.frame(now, cursor?.first, cursor?.second)
            else -> emptyList()
        }
        strokes.forEach(phone::fingerStroke)
        fingerPress.missedMm?.let { log("指先：押さずに離れた（一番低くて %.1f mm）".format(it)) }
        phone.fingerAboveMm = at?.aboveMm
    }

    private fun pressFor(film: PuckFollower.Film) =
        FingerCursor.Press(if (film == PuckFollower.Film.PATTERN) FingerCursor.Press.Limits.PATTERN else FingerCursor.Press.Limits.ARUCO)

    /** Every 2 s while a hand is seen: where its fingertips are on the face, and whether the cursor is on. */
    private fun logFingerCursor(now: Long, onPuck: PuckFollower.OnPuck?, at: FingerCursor.OnFace?) {
        if (now - fingerLogMs < FINGER_LOG_MS || alignGuide.guide != null) return
        val tips = fingertips.inWorld()
        if (tips.isEmpty()) return
        fingerLogMs = now
        if (onPuck == null) return log("指のカーソル：手は見えるが、パックが見えない")
        val worldToHead = onPuck.headToWorld.inverse()
        val all = fingertips.handsInWorld().joinToString { (tip, palm) ->
            val tipAt = FingerCursor.onFaceAll(listOf(worldToHead.apply(tip)), onPuck.faceToHead).single()
            val palmAbove = palm?.let { FingerCursor.onFaceAll(listOf(worldToHead.apply(it)), onPuck.faceToHead, 0.0).single().aboveMm }
            "x %.0f y %.0f 高さ %.0f 手のひら %s".format(tipAt.xMm, tipAt.yMm, tipAt.aboveMm, palmAbove?.let { "%.0f".format(it) } ?: "-")
        }
        log("指のカーソル：${if (at != null) "出す" else "出さない"}（指先 mm：$all）")
    }

    /** Opens or closes the cover toward the dial's stop, and tells the app how far it is open. */
    private fun foldCover(frameTimeNanos: Long) {
        val seconds = if (lastFoldNanos == 0L) 0f else (frameTimeNanos - lastFoldNanos) / 1e9f
        lastFoldNanos = frameTimeNanos
        // The cover's film in view: its real angle; else it stays, and the Fold button moves it
        val seen = follower.latest()?.takeIf { it.uptimeMs != lastCoverSeenMs }?.let { onPuck ->
            lastCoverSeenMs = onPuck.uptimeMs
            onPuck.coverOpeningDeg
        }
        val moved = if (seen != null) fold.follow(seen) else fold.advance(seconds)
        if (moved || sentOpeningDeg.isNaN()) placeCover()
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
            is HostRequest.ShowModel -> stage?.show(request.key, request.glb, request.where,
                // Dragged off the puck, the space screen is still its small self, near the hand
                SpaceHome.modelSizeM(request.sizeM, isNearHand = request.where == P.WHERE_SPACE && (spaceOnPuck || spaceScale < 1f)))
                ?: log("model: no session yet")
            HostRequest.HideModel -> {
                stage?.hide()
                puckScene?.clear()
            }
            HostRequest.Close -> closePuckPhone()
            is HostRequest.PutModel -> puckScene?.put(request.key, request.glb, request.x, request.y, request.z)
                ?: log("puck 3D: no session yet")
            is HostRequest.MoveModel -> puckScene?.move(request.key, request.x, request.y, request.z)
        }
    }

    /**
     * Where a model of [sizeM] shown in space stands (its base): over the puck, on the space screen's bottom edge (so
     * it rises from just above the puck, not into the hand); elsewhere centred on the screen. Read when it is shown.
     */
    private fun spaceModelBase(sizeM: Float): Pose {
        val panel = spacePanel
        val drop = if (spaceOnPuck && panel != null) panel.size.height * spaceScale / 2f else sizeM / 2f
        return Pose(spaceHome.translation - spaceHome.rotation * Vector3(0f, drop, 0f), spaceHome.rotation)
    }

    /**
     * After [CALL_DELAY_MS] (to look away from this window, where the button is, to where the screen should be), the
     * space screen moves before the eyes, facing them. It stays there for every app, and the next model shown in space
     * stands there.
     */
    private fun callSpaceToEyes() {
        callJob?.cancel()
        log("space: %.0f 秒後に目線の前へ".format(CALL_DELAY_MS / 1000f))
        callJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(CALL_DELAY_MS)
            val s = session ?: return@launch log("space: no session yet")
            val head = follower.headNow() ?: return@launch log("space: 頭の位置が取れていない")
            val pose = s.activityPoseOf(head)
            val forward = pose.rotation * Vector3(0f, 0f, -1f)
            val t = pose.translation
            val place = SpaceHome.inFrontOf(t.x, t.y, t.z, forward.x, forward.y, forward.z) ?: return@launch log("space: 向きが取れない")
            spaceHome = Pose(Vector3(place.x, place.y, place.z), Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), place.turnDeg))
            spaceOnPuck = false
            spaceScale = 1f
            popOutStartNanos = null
            spacePanel?.setPose(spaceHome)
            spacePanel?.setScale(spaceScale)
            log("space: 目線の前へ（%.2f %.2f %.2f、向き %.0f°）".format(place.x, place.y, place.z, place.turnDeg))
        }
    }

    /**
     * While the puck is tracked, the space screen stands just above it, small, facing the head, and follows it
     * smoothly ([SPACE_FOLLOW_PART] of the way each frame, against the tracking's shake); unseen, it stays.
     */
    private fun placeSpaceOnPuck() {
        val panel = spacePanel ?: return
        if (!spaceOnPuck || !following || !panel.isEnabled()) return
        val s = session ?: return
        val onPuck = follower.latest() ?: return
        val puck = s.activityPoseOf(onPuck.panelToWorld).translation
        val head = s.activityPoseOf(onPuck.headToWorld).translation
        val width = panel.size.width
        if (!(width > 0f)) return
        spaceScale = SpaceHome.ON_PUCK_WIDTH_M / width
        val place = SpaceHome.abovePuck(puck.x, puck.y, puck.z, head.x, head.z, panel.size.height * spaceScale) ?: return
        val target = Vector3(place.x, place.y, place.z)
        val now = spaceHome.translation
        val off = (target - now).length
        // Far off (just shown, or the puck came back elsewhere): straight there
        val moved = if (!off.isFinite() || off > SPACE_JUMP_M) target else now + (target - now) * SPACE_FOLLOW_PART
        // The head's small moves do not turn the screen: only a turn past the dead band
        val turnOff = abs(((place.turnDeg - spaceTurnDeg + 540f) % 360f) - 180f)
        if (turnOff > SPACE_TURN_DEAD_DEG || off > SPACE_JUMP_M) spaceTurnDeg = place.turnDeg
        val still = (moved - now).length < SPACE_STILL_M && spaceHome.rotation == turnQuaternion(spaceTurnDeg)
        spaceHome = Pose(moved, turnQuaternion(spaceTurnDeg))
        if (popOutStartNanos != null || still) return // the fly-out goes there; or nothing to move
        panel.setPose(spaceHome)
        if (panel.getScale() != spaceScale) panel.setScale(spaceScale)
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
        val from = phonePanel?.getPose()?.translation ?: spaceHome.translation
        val t = ((frameTimeNanos - start) / 1e9f / POP_OUT_SECONDS).coerceIn(0f, 1f)
        val eased = 1f - (1f - t) * (1f - t) * (1f - t) // fast out of the puck, settling into place
        panel.setPose(Pose(from + (spaceHome.translation - from) * eased, spaceHome.rotation))
        panel.setScale(spaceScale * (POP_OUT_START_SCALE + (1f - POP_OUT_START_SCALE) * eased))
        if (t >= 1f) popOutStartNanos = null
    }

    /** Test 2: move the panel a little every frame (later: follow the tracked puck). */
    private fun placePhonePanel(frameTimeNanos: Long) {
        val panel = phonePanel ?: return
        // While aligning by finger nothing may stand before the eyes
        val isAligning = alignGuide.guide != null && follower.latest() == null
        if (following && !isAligning && placeOnPuck(panel)) return
        puckScreenPlace.reset()
        if (panel.getScale() != 1f) panel.setScale(1f)
        if (panel.getAlpha() != 1f) panel.setAlpha(1f)
        val t = (frameTimeNanos - startNanos) / 1e9f
        val dx = if (swaying) SWAY_M * sin(t) else 0f
        panel.setPose(Pose(Vector3(phoneHome.x + dx, phoneHome.y, phoneHome.z), bookTurn()))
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
            panel.addComponent(MovableComponent.createCustomMovable(s, false, mainExecutor, homeMover { spaceOnPuck = false; spaceHome = upright(it); panel.setPose(spaceHome) }))
        }
    }

    /** No system pointer (a hand's ray, the pad's) over the puck screen: the finger is shown by the ring or the app. */
    private fun hidePointer(s: Session) {
        val component = SpatialPointerComponent.create(s)
        val isAdded = phonePanel?.addComponent(component) ?: return
        if (isAdded) component.spatialPointerIcon = SpatialPointerIcon.NONE
        log("puck screen's system pointer hidden: $isAdded")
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

    private fun turnQuaternion(deg: Float) = Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), deg)

    /** [pose] turned about y only, as its +z points (the screen kept upright, and models in front of it stand up). */
    private fun upright(pose: Pose): Pose {
        val facing = pose.rotation * Vector3(0f, 0f, 1f)
        val turn = if (facing.x * facing.x + facing.z * facing.z < 1e-6f) 0f
            else Math.toDegrees(kotlin.math.atan2(facing.x, facing.z).toDouble()).toFloat()
        return Pose(pose.translation, Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), turn))
    }

    private fun homeMover(moveTo: (Pose) -> Unit) = object : EntityMoveListener {
        override fun onMoveUpdate(entity: Entity, currentInputRay: Ray, currentPose: Pose, currentScale: Float) =
            moveTo(currentPose)

        override fun onMoveEnd(entity: Entity, finalInputRay: Ray, finalPose: Pose, finalScale: Float, updatedParent: Entity?) {
            moveTo(finalPose)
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

    /**
     * The bar, and the tools when asked for. The rest of the window is clear but there: the pad's events that land
     * on it still go to the puck screen ([dispatchTouchEvent]).
     */
    private fun buildMainWindow(): View {
        window.setFormat(PixelFormat.TRANSLUCENT)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        tools = buildTools().apply { visibility = View.GONE }
        bar = ControlBar(this, ControlBar.Actions(
            nextApp = { phone.resetPointer(); appLink.switchToNext() },
            spaceHere = ::callSpaceToEyes,
            patterns = { startActivity(Intent(this, PatternActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            tools = { tools.visibility = if (tools.visibility == View.VISIBLE) View.GONE else View.VISIBLE },
            close = ::closePuckPhone,
        ))
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(tools)
        }
    }

    private fun buildTools(): LinearLayout {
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
            addView(button("Space on puck") { spaceOnPuck = true; log("space: パックの上へ") })
            addView(button("Fold") { log("fold: to %.0f°".format(fold.next())) })
            addView(button("Follow puck") {
                following = !following
                if (following) startFollowing() else { fingerAlign.stop(); follower.stop(); fingertips.stop() }
                log("follow puck: $following")
            })
            addView(button("Film") { switchFilm() })
            addView(button("Assist") { log("追跡の補助：${follower.nextAssist()}") })
            addView(button("Align by finger") { toggleFingerAlign() })
            addView(button("Pad map") { togglePadMap() })
            addView(button("Clear align") {
                if (follower.film == PuckFollower.Film.PATTERN) return@button log("指で合わせた結果は ArUco のフィルム用（Film ボタンで切り替えてから消す）")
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
        private const val FOLLOW_REQUEST = 1
        private const val STATE_IS_SINGLE = "isSingle"
        private const val STATE_APP = "app"
        private const val ALIGN_GUIDE_HEIGHT_PX = 560
        /** Between the main window and the puck screen beside it. */
        private const val BESIDE_GAP_M = 0.05f

        // The trackpad is about 58 x 131 mm; this shows it twice as large to be easy to see.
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
        /** Time to turn from this window to where the space screen should go. */
        private const val CALL_DELAY_MS = 2000L
        /** Over the puck, the space screen moves this part of the way to its place each frame. */
        private const val SPACE_FOLLOW_PART = 0.25f
        /** Further than this from its place, it goes there at once. */
        private const val SPACE_JUMP_M = 0.3f
        /** Over the puck: closer than this to its place, the screen is not moved (no call each frame). */
        private const val SPACE_STILL_M = 0.0005f
        private const val SPACE_TURN_DEAD_DEG = 4f
        private const val MIN_PANEL_M = 0.01f
        /** 1280 px wide is 0.8 m, about 40° at 1.1 m: inside AURA's field of view. */
        private const val SPACE_PX_PER_M = 1600f
        private const val POP_OUT_SECONDS = 0.6f
        /** About the puck screen's width over the space screen's. */
        private const val POP_OUT_START_SCALE = 0.15f
    }
}
