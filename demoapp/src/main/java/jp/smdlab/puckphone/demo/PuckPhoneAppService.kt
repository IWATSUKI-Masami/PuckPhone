package jp.smdlab.puckphone.demo

import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.TransactionTooLargeException
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.View
import jp.smdlab.puckphone.demo.maze.Vec3
import jp.smdlab.puckphone.demo.PuckPhoneProtocol as P

/** A screen that wants the puck's tilt (the maze). */
interface GravityListener {
    /** The world's gravity in the puck's screen frame (x right, y down, z out of the screen), m/s². */
    fun onGravity(gravity: Vec3)
}

/**
 * A PuckPhone app: the screen on the puck, and optionally a larger one in space. Both are made by
 * the same object, so they can share the app's state (the memo's text, the game).
 */
interface PuckPhoneApp {
    /** The screen on the puck; it gets the trackpad's touches. */
    fun createScreen(context: Context): View

    /** The screen in space, or null for none. Its size is declared in the service's meta-data. */
    fun createSpaceScreen(context: Context): View? = null

    /** The space screen was taken down; drop any reference to it. */
    fun onSpaceScreenGone() = Unit

    /**
     * The screen on a folio case's cover (left of the puck when opened), or null for none. Its size is
     * declared in the service's meta-data [P.META_COVER_SCREEN].
     */
    fun createCoverScreen(context: Context): View? = null

    /** The cover screen was taken down; drop any reference to it. */
    fun onCoverScreenGone() = Unit

    /** How far the folio cover is open, degrees: 180 flat beside the puck, 90 standing, 0 closed. */
    fun onFold(openingDeg: Float) = Unit

    /** The app is done (its service ends): release players and the like. */
    fun close() = Unit

    /** The host to ask for space effects, given while the puck screen is shown; null when it goes. */
    fun onHost(host: PuckHost?) = Unit
}

/** What an app may ask of the host, beyond drawing its screens. */
interface PuckHost {
    /** Whether models put on the puck are drawn there (the app's own preview has no 3D). */
    val drawsPuckModels: Boolean
        get() = true

    /** Fly the space screen out of the puck to its place in space. */
    fun popOut()

    /**
     * Show a 3D model (glTF binary) on the puck, standing on its screen, or in space.
     * @param key names the model, so the host can keep it loaded
     * @param sizeM the model's largest side, m
     */
    fun showModel(key: String, glb: ByteArray, where: Int, sizeM: Float)

    /** Takes every 3D model away (the shown one and the placed ones). */
    fun hideModel()

    /**
     * Puts a 3D model on the puck's screen in the slot [key] (replacing what was there), at ([x], [y]) in the
     * screen's pixels and [z] px out of it. The model is built in the screen's pixels, +y up the screen, +z out.
     */
    fun putModel(key: String, glb: ByteArray, x: Float, y: Float, z: Float)

    /** Moves the model in the slot [key] (as [putModel]). */
    fun moveModel(key: String, x: Float, y: Float, z: Float)
}

/** [PuckHost] over the messenger the host attached the puck screen with. */
private class MessengerHost(private val host: Messenger) : PuckHost {
    override fun popOut() = send(Message.obtain(null, P.MSG_POP_OUT))

    override fun showModel(key: String, glb: ByteArray, where: Int, sizeM: Float) {
        if (glb.size > P.MAX_MODEL_BYTES) {
            Log.w(TAG, "model $key is ${glb.size} bytes, over ${P.MAX_MODEL_BYTES}: not sent")
            return
        }
        send(Message.obtain(null, P.MSG_SHOW_MODEL).apply {
            data = Bundle().apply {
                putString(P.KEY_MODEL_KEY, key)
                putByteArray(P.KEY_MODEL_BYTES, glb)
                putInt(P.KEY_MODEL_WHERE, where)
                putFloat(P.KEY_MODEL_SIZE_M, sizeM)
            }
        })
    }

    override fun hideModel() = send(Message.obtain(null, P.MSG_HIDE_MODEL))

    override fun putModel(key: String, glb: ByteArray, x: Float, y: Float, z: Float) {
        if (glb.size > P.MAX_MODEL_BYTES) {
            Log.w(TAG, "model $key is ${glb.size} bytes, over ${P.MAX_MODEL_BYTES}: not sent")
            return
        }
        send(Message.obtain(null, P.MSG_PUT_MODEL).apply {
            data = place(key, x, y, z).apply { putByteArray(P.KEY_MODEL_BYTES, glb) }
        })
    }

    override fun moveModel(key: String, x: Float, y: Float, z: Float) =
        send(Message.obtain(null, P.MSG_MOVE_MODEL).apply { data = place(key, x, y, z) })

    private fun place(key: String, x: Float, y: Float, z: Float) = Bundle().apply {
        putString(P.KEY_MODEL_KEY, key)
        putFloat(P.KEY_X, x)
        putFloat(P.KEY_Y, y)
        putFloat(P.KEY_Z, z)
    }

    private fun send(msg: Message) {
        try {
            host.send(msg)
        } catch (e: TransactionTooLargeException) {
            Log.w(TAG, "message ${msg.what} too large for the binder", e)
        } catch (e: RemoteException) {
            Log.w(TAG, "host gone", e)
        }
    }

    private companion object {
        const val TAG = "PuckPhoneDemo"
    }
}

/**
 * The app's side of the PuckPhone protocol: draws [app]'s screens into the host's windows with
 * SurfaceControlViewHost and passes on the touches and the tilt the host sends.
 * A PuckPhone app is a service with the action [P.ACTION] that extends this class.
 */
abstract class PuckPhoneAppService : Service() {

    protected abstract val app: PuckPhoneApp

    private class Shown(val host: SurfaceControlViewHost, val view: View)

    /** By role: [P.ROLE_PUCK], [P.ROLE_SPACE], [P.ROLE_COVER]. */
    private val shown = mutableMapOf<Int, Shown>()

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                P.MSG_ATTACH -> attach(msg.data, msg.replyTo)
                P.MSG_TOUCH -> touch(msg.data)
                P.MSG_GRAVITY -> gravity(msg.data)
                P.MSG_FOLD -> fold(msg.data)
                P.MSG_DETACH -> detach(msg.data.getInt(P.KEY_ROLE, P.ROLE_PUCK))
                else -> super.handleMessage(msg)
            }
        }
    }
    private val messenger = Messenger(handler)

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        // close first, while the app can still reach the host (to take its 3D model away)
        app.close()
        shown.keys.toList().forEach(::detach)
        super.onDestroy()
    }

    private fun attach(data: Bundle, replyTo: Messenger?) {
        val role = data.getInt(P.KEY_ROLE, P.ROLE_PUCK)
        val hostToken = data.getBinder(P.KEY_HOST_TOKEN)
        val display = getSystemService(DisplayManager::class.java).getDisplay(data.getInt(P.KEY_DISPLAY_ID))
        val width = data.getInt(P.KEY_WIDTH)
        val height = data.getInt(P.KEY_HEIGHT)
        if (hostToken == null || display == null || replyTo == null || width <= 0 || height <= 0) {
            Log.w(TAG, "attach: bad request role=$role token=$hostToken display=$display size=${width}x$height")
            return
        }
        detach(role)
        val view = when (role) {
            P.ROLE_PUCK -> app.createScreen(this)
            P.ROLE_SPACE -> app.createSpaceScreen(this)
            P.ROLE_COVER -> app.createCoverScreen(this)
            else -> null
        }
        if (view == null) {
            Log.w(TAG, "attach: no screen for role $role")
            return
        }
        val host = SurfaceControlViewHost(this, display, hostToken)
        host.setView(view, width, height)
        shown[role] = Shown(host, view)
        val reply = Message.obtain(null, P.MSG_SURFACE_PACKAGE).apply {
            this.data = Bundle().apply {
                putParcelable(P.KEY_SURFACE_PACKAGE, host.surfacePackage)
                putInt(P.KEY_ROLE, role)
            }
        }
        try {
            replyTo.send(reply)
        } catch (e: RemoteException) {
            Log.w(TAG, "attach: the host is gone", e)
            detach(role)
            return
        }
        if (role == P.ROLE_PUCK) app.onHost(MessengerHost(replyTo))
        Log.i(TAG, "${javaClass.simpleName}: attached role $role ${width}x$height on display ${display.displayId}")
    }

    private fun touch(data: Bundle) {
        val event = data.getParcelable(P.KEY_EVENT, MotionEvent::class.java) ?: return
        val view = shown[P.ROLE_PUCK]?.view
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_EXIT ->
                view?.dispatchGenericMotionEvent(event)
            else -> view?.dispatchTouchEvent(event)
        }
        event.recycle()
    }

    private fun gravity(data: Bundle) {
        val g = data.getFloatArray(P.KEY_GRAVITY)?.takeIf { it.size == 3 } ?: return
        val v = Vec3(g[0], g[1], g[2])
        shown.values.forEach { (it.view as? GravityListener)?.onGravity(v) }
    }

    private fun fold(data: Bundle) {
        val degrees = data.getFloat(P.KEY_OPENING_DEG, Float.NaN)
        if (degrees.isFinite()) app.onFold(degrees.coerceIn(0f, 180f))
    }

    private fun detach(role: Int) {
        val gone = shown.remove(role)
        gone?.host?.release()
        when (role) {
            P.ROLE_PUCK -> app.onHost(null)
            // only for a screen that was shown
            P.ROLE_SPACE -> if (gone != null) app.onSpaceScreenGone()
            P.ROLE_COVER -> if (gone != null) app.onCoverScreenGone()
        }
    }

    private companion object {
        const val TAG = "PuckPhoneDemo"
    }
}
