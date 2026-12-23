package jp.smdlab.puckphone.sdk

import android.app.Service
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
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P

/**
 * The app's side of the PuckPhone protocol: draws [app]'s screens into the host's windows with
 * SurfaceControlViewHost and passes on the touches and the tilt the host sends.
 * A PuckPhone app is a service with the action [P.ACTION] that extends this class.
 * Only PuckPhone is given the screens ([HostGate]).
 */
abstract class PuckPhoneAppService : Service() {

    /** Made once for the service's life; `by lazy` when it needs the service as its context. */
    protected abstract val app: PuckPhoneApp

    private class Shown(val host: SurfaceControlViewHost, val view: View)

    /** By role: [P.ROLE_PUCK], [P.ROLE_SPACE], [P.ROLE_COVER]. */
    private val shown = mutableMapOf<Int, Shown>()

    private val gate = HostGate { uid -> packageManager.getPackagesForUid(uid).orEmpty().toList() }

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (!gate.lets(msg.what, msg.sendingUid)) {
                // A stranger could fill the log with its touches
                if (msg.what == P.MSG_ATTACH) Log.w(TAG, "attach: refused, uid ${msg.sendingUid} is not ${P.HOST_PACKAGE}")
                return
            }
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
        detach(P.ROLE_SPACE)
        detach(P.ROLE_COVER)
        // Before the puck screen goes, while the app can still reach the host (to take its 3D model away)
        app.close()
        detach(P.ROLE_PUCK)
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
        shown.values.forEach { it.view.dispatchGravity(g[0], g[1], g[2]) }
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
}
