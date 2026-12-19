package jp.smdlab.puckphone.host

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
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
import jp.smdlab.puckphone.host.PuckPhoneProtocol as P

/**
 * The host's side of the PuckPhone protocol: binds one of the installed PuckPhone apps, asks it to
 * draw into the phone screen's SurfaceView and forwards trackpad touches and the puck's tilt to it.
 */
class PhoneAppConnection(
    private val context: Context,
    private val log: (String) -> Unit,
) {
    private var remote: Messenger? = null
    private var bound = false
    private var appIndex = 0
    private var pendingSurface: SurfaceView? = null
    private var shownIn: SurfaceView? = null
    private var shownPackage: SurfacePackage? = null
    /** Counts attach requests; a reply to an older one (an app switched away from) is dropped. */
    private var generation = 0

    /** A reply channel for one attach request. */
    private fun repliesFor(requested: Int) = Messenger(Handler(Looper.getMainLooper()) { msg ->
        if (msg.what == P.MSG_SURFACE_PACKAGE) onSurfacePackage(msg, requested)
        true
    })

    private fun onSurfacePackage(msg: Message, requested: Int) {
        val pkg = msg.data.getParcelable(P.KEY_SURFACE_PACKAGE, SurfacePackage::class.java)
        if (requested != generation) {
            pkg?.release()
            return log("app: dropped a reply from an app no longer shown")
        }
        val target = pendingSurface
        if (pkg == null || target == null) return log("app: surface package missing")
        target.setChildSurfacePackage(pkg)
        shownPackage?.release()
        shownPackage = pkg
        shownIn = target
        log("app: surface package shown")
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            remote = Messenger(service)
            log("app: connected ${name.flattenToShortString()}")
            pendingSurface?.let(::attach)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            remote = null
            shownIn = null
            log("app: disconnected")
        }
    }

    fun connect() {
        val found = installedApps()
        log("app: ${found.size} PuckPhone app(s) installed: ${found.joinToString { it.name.substringAfterLast('.') }}")
        if (found.isEmpty()) return
        val info = found[appIndex.mod(found.size)]
        val intent = Intent(P.ACTION).setClassName(info.packageName, info.name)
        // Even a bind that returns false must be unbound, so it counts as bound here
        val ok = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        bound = true
        log("app: bind ${info.name.substringAfterLast('.')} = $ok")
    }

    fun disconnect() {
        if (remote != null) send(Message.obtain(null, P.MSG_DETACH))
        if (bound) context.unbindService(connection)
        bound = false
        remote = null
        shownIn = null
        generation++
    }

    /** Shows the next installed PuckPhone app on the phone screen. */
    fun switchToNext() {
        disconnect()
        appIndex++
        connect() // onServiceConnected attaches it to the surface that is still there
    }

    private fun installedApps() = context.packageManager.queryIntentServices(Intent(P.ACTION), 0)
        .mapNotNull { it.serviceInfo }
        .sortedBy { it.name }

    /** Called when the phone screen's surface exists; sends the request once the app is bound. */
    fun attach(surface: SurfaceView) {
        pendingSurface = surface
        val token = surface.hostToken
        val display = surface.display
        if (remote == null || token == null || display == null) return
        val msg = Message.obtain(null, P.MSG_ATTACH).apply {
            replyTo = repliesFor(++generation)
            data = Bundle().apply {
                putBinder(P.KEY_HOST_TOKEN, token)
                putInt(P.KEY_DISPLAY_ID, display.displayId)
                putInt(P.KEY_WIDTH, surface.width)
                putInt(P.KEY_HEIGHT, surface.height)
            }
        }
        log("app: attach ${surface.width}x${surface.height} display=${display.displayId}")
        send(msg)
    }

    fun detach() {
        shownIn = null
        generation++
        if (remote != null) send(Message.obtain(null, P.MSG_DETACH))
    }

    fun sendTouch(event: MotionEvent) {
        if (shownIn == null) return
        val msg = Message.obtain(null, P.MSG_TOUCH).apply {
            data = Bundle().apply { putParcelable(P.KEY_EVENT, event) }
        }
        send(msg)
    }

    /** The world's gravity in the puck's screen frame (x right, y down the screen, z out of it), m/s². */
    fun sendGravity(x: Float, y: Float, z: Float) {
        if (shownIn == null) return
        val msg = Message.obtain(null, P.MSG_GRAVITY).apply {
            data = Bundle().apply { putFloatArray(P.KEY_GRAVITY, floatArrayOf(x, y, z)) }
        }
        send(msg)
    }

    private fun send(msg: Message) {
        try {
            remote?.send(msg)
        } catch (e: RemoteException) {
            log("app: send failed $e")
        }
    }
}
