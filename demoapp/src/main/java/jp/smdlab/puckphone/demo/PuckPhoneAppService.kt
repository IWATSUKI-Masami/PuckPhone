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
 * The app's side of the PuckPhone protocol: draws [createScreen] into the host's window with
 * SurfaceControlViewHost and passes on the touches and the tilt the host sends.
 * A PuckPhone app is a service with the action [P.ACTION] that extends this class.
 */
abstract class PuckPhoneAppService : Service() {

    private var viewHost: SurfaceControlViewHost? = null
    private var screen: View? = null

    /** The app's phone screen; it fills the size the host asks for. */
    protected abstract fun createScreen(context: Context): View

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                P.MSG_ATTACH -> attach(msg.data, msg.replyTo)
                P.MSG_TOUCH -> touch(msg.data)
                P.MSG_GRAVITY -> gravity(msg.data)
                P.MSG_DETACH -> detach()
                else -> super.handleMessage(msg)
            }
        }
    }
    private val messenger = Messenger(handler)

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    private fun attach(data: Bundle, replyTo: Messenger?) {
        val hostToken = data.getBinder(P.KEY_HOST_TOKEN)
        val display = getSystemService(DisplayManager::class.java).getDisplay(data.getInt(P.KEY_DISPLAY_ID))
        val width = data.getInt(P.KEY_WIDTH)
        val height = data.getInt(P.KEY_HEIGHT)
        if (hostToken == null || display == null || replyTo == null || width <= 0 || height <= 0) {
            Log.w(TAG, "attach: bad request token=$hostToken display=$display size=${width}x$height")
            return
        }
        detach()
        val view = createScreen(this)
        val host = SurfaceControlViewHost(this, display, hostToken)
        host.setView(view, width, height)
        viewHost = host
        screen = view
        val reply = Message.obtain(null, P.MSG_SURFACE_PACKAGE).apply {
            this.data = Bundle().apply { putParcelable(P.KEY_SURFACE_PACKAGE, host.surfacePackage) }
        }
        try {
            replyTo.send(reply)
        } catch (e: RemoteException) {
            Log.w(TAG, "attach: the host is gone", e)
            detach()
            return
        }
        Log.i(TAG, "${javaClass.simpleName}: attached ${width}x$height on display ${display.displayId}")
    }

    private fun touch(data: Bundle) {
        val event = data.getParcelable(P.KEY_EVENT, MotionEvent::class.java) ?: return
        screen?.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun gravity(data: Bundle) {
        val g = data.getFloatArray(P.KEY_GRAVITY)?.takeIf { it.size == 3 } ?: return
        (screen as? GravityListener)?.onGravity(Vec3(g[0], g[1], g[2]))
    }

    private fun detach() {
        viewHost?.release()
        viewHost = null
        screen = null
    }

    private companion object {
        const val TAG = "PuckPhoneDemo"
    }
}
