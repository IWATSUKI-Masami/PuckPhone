package jp.smdlab.puckphone.demo

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import jp.smdlab.puckphone.demo.PuckPhoneProtocol as P

/**
 * A minimal PuckPhone app: draws a counter UI into the host's window with SurfaceControlViewHost
 * and takes the touches the host forwards from the puck's trackpad.
 */
class DemoPhoneAppService : Service() {

    private var viewHost: SurfaceControlViewHost? = null
    private var root: View? = null
    private var count = 0

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                P.MSG_ATTACH -> attach(msg.data, msg.replyTo)
                P.MSG_TOUCH -> touch(msg.data)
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
        val view = buildUi()
        val host = SurfaceControlViewHost(this, display, hostToken)
        host.setView(view, width, height)
        viewHost = host
        root = view
        val reply = Message.obtain(null, P.MSG_SURFACE_PACKAGE).apply {
            this.data = Bundle().apply { putParcelable(P.KEY_SURFACE_PACKAGE, host.surfacePackage) }
        }
        replyTo.send(reply)
        Log.i(TAG, "attached ${width}x$height on display ${display.displayId}")
    }

    private fun touch(data: Bundle) {
        val event = data.getParcelable(P.KEY_EVENT, MotionEvent::class.java) ?: return
        root?.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun detach() {
        viewHost?.release()
        viewHost = null
        root = null
    }

    private fun buildUi(): View {
        val counter = TextView(this).apply {
            textSize = 64f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            text = count.toString()
        }
        val button = Button(this).apply {
            text = "+1"
            textSize = 28f
            setOnClickListener {
                count += 1
                counter.text = count.toString()
            }
        }
        val title = TextView(this).apply {
            text = "PuckPhone Demo\n(別アプリのUI)"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(30, 110, 200))
            val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
            addView(title, LinearLayout.LayoutParams(wrap, wrap))
            addView(counter, LinearLayout.LayoutParams(wrap, wrap))
            addView(button, LinearLayout.LayoutParams(wrap, wrap))
        }
    }

    private companion object {
        const val TAG = "PuckPhoneDemo"
    }
}
