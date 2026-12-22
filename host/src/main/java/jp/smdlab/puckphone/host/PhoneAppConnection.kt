package jp.smdlab.puckphone.host

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.view.MotionEvent
import android.view.SurfaceControlViewHost.SurfacePackage
import android.view.SurfaceView
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P

/** A screen's panel with no app drawn in it: dark, to show where it is. */
val EMPTY_SCREEN: Int = android.graphics.Color.argb(255, 40, 40, 48)

/**
 * The host's side of the PuckPhone protocol: binds one of the installed PuckPhone apps, asks it to
 * draw into the puck screen's SurfaceView (and the space panel's, if the app has a space screen)
 * and forwards trackpad touches and the puck's tilt to it.
 *
 * @param onSpaceScreen called when an app is chosen, with its space screen's size in px, or null
 *   when it has none: the host shows, sizes or hides its space panel accordingly.
 * @param onCoverScreen the same for the folio cover's screen.
 * @param onApp called when an app is chosen, with its name; null when there is none to show.
 */
class PhoneAppConnection(
    private val context: Context,
    private val log: (String) -> Unit,
    private val onSpaceScreen: (size: Pair<Int, Int>?) -> Unit = {},
    private val onRequest: (HostRequest) -> Unit = {},
    private val onCoverScreen: (size: Pair<Int, Int>?) -> Unit = {},
    private val onApp: (name: String?) -> Unit = {},
) {
    /** One of the app's screens and the SurfaceView it is drawn into. */
    private class Slot(val role: Int) {
        var surface: SurfaceView? = null
        /** The size last asked of the app, so a repeated surfaceChanged does not ask again. */
        var requestedSize: Pair<Int, Int>? = null
        /** The attach request a reply must answer; older replies are dropped. */
        var generation = 0
        var shownPackage: SurfacePackage? = null
        var isShown = false
    }

    private val slots = listOf(P.ROLE_PUCK, P.ROLE_SPACE, P.ROLE_COVER).associateWith(::Slot)
    private val puck get() = slots.getValue(P.ROLE_PUCK)
    private var generations = 0

    private var remote: Messenger? = null
    private var bound = false
    private var appIndex = 0
    /** The service asked for by an app's icon; null when the apps take turns. */
    private var wanted: String? = null
    /** The service bound now. */
    private var chosen: String? = null
    /** The service shown, or to be shown once connected. */
    val app: String? get() = chosen ?: wanted
    /** [connect] was called: the panels are there. */
    private var isStarted = false
    private var spaceSize: Pair<Int, Int>? = null
    private var coverSize: Pair<Int, Int>? = null
    /** How the shown app wants the finger shown: [P.META_POINTER]'s value, null for the host's ring. */
    var pointer: String? = null
        private set
    /** The folio cover's opening angle last told, sent again to each app that is shown. */
    private var openingDeg: Float? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            remote = Messenger(service)
            log("app: connected ${name.flattenToShortString()}")
            slots.values.forEach { slot -> slot.surface?.let { attach(slot.role, it) } }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            remote = null
            slots.values.forEach(::forget)
            log("app: disconnected")
        }

        /** The app was updated or removed: this binding never comes back. */
        override fun onBindingDied(name: ComponentName) {
            log("app: binding died")
            disconnect()
            connect()
        }
    }

    /**
     * Shows the app whose [service] (flattened component name) is asked for, now or once connected.
     * Null, when PuckPhone itself is opened, leaves the app shown now, and the apps take turns again.
     */
    fun open(service: String?) {
        wanted = service
        if (!isStarted || (remote != null && (service == null || service == chosen))) return
        disconnect()
        connect()
    }

    fun connect() {
        isStarted = true
        val found = installedApps()
        log("app: ${found.size} PuckPhone app(s) installed: ${found.joinToString { it.name.substringAfterLast('.') }}")
        val names = found.map { ComponentName(it.packageName, it.name).flattenToString() }
        val index = AppChoice.index(names, wanted, appIndex)
        if (index == null) {
            log("app: none to show (wanted: $wanted)")
            onSpaceScreen(null)
            onCoverScreen(null)
            onApp(null)
            return
        }
        appIndex = index
        chosen = names[index]
        val info = found[index]
        onApp(info.loadLabel(context.packageManager).toString())
        spaceSize = P.parseSize(info.metaData?.getString(P.META_SPACE_SCREEN))
        coverSize = P.parseSize(info.metaData?.getString(P.META_COVER_SCREEN))
        pointer = info.metaData?.getString(P.META_POINTER)
        log("app: ${info.name.substringAfterLast('.')} space screen = ${spaceSize ?: "none"}, cover screen = ${coverSize ?: "none"}")
        onSpaceScreen(spaceSize)
        onCoverScreen(coverSize)
        val intent = Intent(P.ACTION).setClassName(info.packageName, info.name)
        // Even a bind that returns false must be unbound, so it counts as bound here
        val ok = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        bound = true
        log("app: bind ${info.name.substringAfterLast('.')} = $ok")
        if (!ok) { // nothing will draw there
            onSpaceScreen(null)
            onCoverScreen(null)
        }
    }

    fun disconnect() {
        if (remote != null) slots.keys.forEach { sendDetach(it) }
        if (bound) context.unbindService(connection)
        bound = false
        chosen = null
        remote = null
        slots.values.forEach(::forget)
    }

    /** Shows the next installed PuckPhone app. */
    fun switchToNext() {
        disconnect()
        wanted = null
        appIndex++
        connect() // onServiceConnected attaches it to the surfaces that are still there
    }

    private fun installedApps(): List<ServiceInfo> =
        context.packageManager.queryIntentServices(Intent(P.ACTION), PackageManager.GET_META_DATA)
            .mapNotNull { it.serviceInfo }
            .sortedBy { it.name }

    /**
     * Called when a screen's surface exists or changes size; asks the app to draw into it once the
     * app is bound. A space (cover) surface is used only when the app has a space (cover) screen.
     */
    fun attach(role: Int, surface: SurfaceView) {
        val slot = slots[role] ?: return
        slot.surface = surface
        if (role == P.ROLE_SPACE && spaceSize == null) return
        if (role == P.ROLE_COVER && coverSize == null) return
        val token = surface.hostToken
        val display = surface.display
        val size = surface.width to surface.height
        if (remote == null || token == null || display == null || size.first <= 0 || size.second <= 0) return
        if (size == slot.requestedSize) return
        slot.requestedSize = size
        slot.generation = ++generations
        val msg = Message.obtain(null, P.MSG_ATTACH).apply {
            replyTo = repliesFor(slot, slot.generation)
            data = Bundle().apply {
                putBinder(P.KEY_HOST_TOKEN, token)
                putInt(P.KEY_DISPLAY_ID, display.displayId)
                putInt(P.KEY_WIDTH, size.first)
                putInt(P.KEY_HEIGHT, size.second)
                putInt(P.KEY_ROLE, role)
            }
        }
        log("app: attach role $role ${size.first}x${size.second} display=${display.displayId}")
        // A request that could not be sent is asked again at the next surface change
        if (!send(msg)) slot.requestedSize = null
    }

    /** Called when a screen's surface goes away. */
    fun detach(role: Int) {
        val slot = slots[role] ?: return
        slot.surface = null
        forget(slot)
        if (remote != null) sendDetach(role)
    }

    fun sendTouch(event: MotionEvent) {
        if (!puck.isShown) return
        val msg = Message.obtain(null, P.MSG_TOUCH).apply {
            data = Bundle().apply { putParcelable(P.KEY_EVENT, event) }
        }
        send(msg)
    }

    /** The world's gravity in the puck's screen frame (x right, y down the screen, z out of it), m/s². */
    fun sendGravity(x: Float, y: Float, z: Float) {
        if (!puck.isShown) return
        val msg = Message.obtain(null, P.MSG_GRAVITY).apply {
            data = Bundle().apply { putFloatArray(P.KEY_GRAVITY, floatArrayOf(x, y, z)) }
        }
        send(msg)
    }

    /** The folio cover's opening angle, degrees (180 flat, 0 closed), to an app with a cover screen. */
    fun sendFold(degrees: Float) {
        openingDeg = degrees
        if (!puck.isShown || coverSize == null) return
        val msg = Message.obtain(null, P.MSG_FOLD).apply {
            data = Bundle().apply { putFloat(P.KEY_OPENING_DEG, degrees) }
        }
        send(msg)
    }

    /** A reply channel for one attach request. */
    private fun repliesFor(slot: Slot, requested: Int) = Messenger(Handler(Looper.getMainLooper()) { msg ->
        when {
            msg.what == P.MSG_SURFACE_PACKAGE -> onSurfacePackage(slot, msg, requested)
            // Requests come over the puck screen's channel, only from the app shown now
            slot.role == P.ROLE_PUCK && requested == slot.generation ->
                runCatching { HostRequest.from(msg, log) }
                    .onFailure { log("app: unreadable request ${msg.what}: $it") }
                    .getOrNull()?.let(onRequest)
        }
        true
    })

    private fun onSurfacePackage(slot: Slot, msg: Message, requested: Int) {
        val pkg = msg.data.getParcelable(P.KEY_SURFACE_PACKAGE, SurfacePackage::class.java)
        if (requested != slot.generation) {
            pkg?.release()
            return log("app: dropped an old reply for role ${slot.role}")
        }
        val target = slot.surface
        if (pkg == null || target == null) return log("app: surface package missing for role ${slot.role}")
        target.setChildSurfacePackage(pkg)
        slot.shownPackage?.release()
        slot.shownPackage = pkg
        slot.isShown = true
        // The app draws the whole screen: no dark panel around or behind it
        (target.parent as? android.view.View)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        log("app: role ${slot.role} shown")
        // A newly shown app learns how far the cover is open
        if (slot.role == P.ROLE_PUCK) openingDeg?.let(::sendFold)
    }

    /** The app no longer draws into this slot (the surface itself may stay for the next app). */
    private fun forget(slot: Slot) {
        slot.shownPackage?.release()
        slot.shownPackage = null
        slot.isShown = false
        (slot.surface?.parent as? android.view.View)?.setBackgroundColor(EMPTY_SCREEN)
        slot.requestedSize = null
        slot.generation = ++generations
    }

    private fun sendDetach(role: Int) {
        send(Message.obtain(null, P.MSG_DETACH).apply { data = Bundle().apply { putInt(P.KEY_ROLE, role) } })
    }

    /** False when the app could not be reached. */
    private fun send(msg: Message): Boolean {
        val target = remote ?: return false
        return try {
            target.send(msg)
            true
        } catch (e: RemoteException) {
            log("app: send failed $e")
            false
        }
    }
}

/** What the shown app asks of the host, beyond drawing its screens. */
sealed interface HostRequest {
    data object PopOut : HostRequest
    class ShowModel(val key: String, val glb: ByteArray, val where: Int, val sizeM: Float) : HostRequest
    data object HideModel : HostRequest
    data object Close : HostRequest
    class PutModel(val key: String, val glb: ByteArray, val x: Float, val y: Float, val z: Float) : HostRequest
    class MoveModel(val key: String, val x: Float, val y: Float, val z: Float) : HostRequest

    companion object {
        /** Reads a request, or null (logged) when it is not one or is malformed. */
        fun from(msg: Message, log: (String) -> Unit): HostRequest? = when (msg.what) {
            P.MSG_POP_OUT -> PopOut
            P.MSG_HIDE_MODEL -> HideModel
            P.MSG_CLOSE -> Close
            P.MSG_SHOW_MODEL -> showModel(msg.data, log)
            P.MSG_PUT_MODEL -> putModel(msg.data, log)
            P.MSG_MOVE_MODEL -> moveModel(msg.data, log)
            else -> null.also { log("app: unknown message ${msg.what}") }
        }

        private fun showModel(data: Bundle, log: (String) -> Unit): ShowModel? {
            val key = data.getString(P.KEY_MODEL_KEY)
            val glb = data.getByteArray(P.KEY_MODEL_BYTES)
            val where = data.getInt(P.KEY_MODEL_WHERE, -1)
            val size = data.getFloat(P.KEY_MODEL_SIZE_M, 0f)
            val isValid = key != null && glb != null && glb.size in 1..P.MAX_MODEL_BYTES &&
                (where == P.WHERE_PUCK || where == P.WHERE_SPACE) && size in MIN_SIZE_M..MAX_SIZE_M
            if (!isValid) {
                log("app: bad model request (key=$key, ${glb?.size} bytes, where=$where, size=$size)")
                return null
            }
            return ShowModel(checkNotNull(key), checkNotNull(glb), where, size)
        }

        private fun putModel(data: Bundle, log: (String) -> Unit): PutModel? {
            val key = slotKey(data)
            val glb = data.getByteArray(P.KEY_MODEL_BYTES)
            val at = place(data)
            if (key == null || glb == null || glb.size !in 1..P.MAX_MODEL_BYTES || at == null) {
                log("app: bad put-model request (key=$key, ${glb?.size} bytes, at=${at?.toList()})")
                return null
            }
            return PutModel(key, glb, at[0], at[1], at[2])
        }

        private fun moveModel(data: Bundle, log: (String) -> Unit): MoveModel? {
            val key = slotKey(data)
            val at = place(data)
            if (key == null || at == null) {
                log("app: bad move-model request (key=$key)")
                return null
            }
            return MoveModel(key, at[0], at[1], at[2])
        }

        private fun slotKey(data: Bundle): String? = data.getString(P.KEY_MODEL_KEY)?.takeIf { it.length in 1..MAX_KEY_LENGTH }

        /** x, y, z px, each finite and within a few screens of the screen. */
        private fun place(data: Bundle): FloatArray? {
            val at = floatArrayOf(data.getFloat(P.KEY_X, Float.NaN), data.getFloat(P.KEY_Y, Float.NaN), data.getFloat(P.KEY_Z, Float.NaN))
            return at.takeIf { a -> a.all { it.isFinite() && kotlin.math.abs(it) <= MAX_PLACE_PX } }
        }

        private const val MAX_KEY_LENGTH = 64
        private const val MAX_PLACE_PX = 8192f
        private const val MIN_SIZE_M = 0.01f
        private const val MAX_SIZE_M = 3f
    }
}
