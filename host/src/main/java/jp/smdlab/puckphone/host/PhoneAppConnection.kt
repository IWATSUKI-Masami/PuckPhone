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
 * The host's side of the PuckPhone protocol: binds the first installed PuckPhone app, asks it to
 * draw into the phone screen's SurfaceView and forwards trackpad touches to it.
 */
class PhoneAppConnection(
    private val context: Context,
    private val log: (String) -> Unit,
) {
    private var remote: Messenger? = null
    private var pendingSurface: SurfaceView? = null
    private var shownIn: SurfaceView? = null

    private val replies = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what != P.MSG_SURFACE_PACKAGE) return super.handleMessage(msg)
            val pkg = msg.data.getParcelable(P.KEY_SURFACE_PACKAGE, SurfacePackage::class.java)
            val target = pendingSurface
            if (pkg == null || target == null) return log("app: surface package missing")
            target.setChildSurfacePackage(pkg)
            shownIn = target
            log("app: surface package shown")
        }
    })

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
        val found = context.packageManager.queryIntentServices(Intent(P.ACTION), 0)
        log("app: ${found.size} PuckPhone app(s) installed")
        val info = found.firstOrNull()?.serviceInfo ?: return
        val intent = Intent(P.ACTION).setClassName(info.packageName, info.name)
        val bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        log("app: bind ${info.packageName} = $bound")
    }

    fun disconnect() {
        if (remote != null) send(Message.obtain(null, P.MSG_DETACH))
        runCatching { context.unbindService(connection) }
        remote = null
    }

    /** Called when the phone screen's surface exists; sends the request once the app is bound. */
    fun attach(surface: SurfaceView) {
        pendingSurface = surface
        val token = surface.hostToken
        val display = surface.display
        if (remote == null || token == null || display == null) return
        val msg = Message.obtain(null, P.MSG_ATTACH).apply {
            replyTo = replies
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
        if (remote != null) send(Message.obtain(null, P.MSG_DETACH))
    }

    fun sendTouch(event: MotionEvent) {
        if (shownIn == null) return
        val msg = Message.obtain(null, P.MSG_TOUCH).apply {
            data = Bundle().apply { putParcelable(P.KEY_EVENT, event) }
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
