package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Color
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import jp.smdlab.puckphone.host.PuckPhoneProtocol as P

/**
 * The large screen in space that a PuckPhone app may draw besides the puck screen (the memo's
 * text, a video). It fills its panel; when the panel is resized for another app, the app is asked
 * again at the new size.
 */
class SpaceScreenView(context: Context, private val appLink: PhoneAppConnection) : FrameLayout(context) {

    private val surface = SurfaceView(context)

    init {
        setBackgroundColor(Color.argb(255, 40, 40, 48))
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                appLink.attach(P.ROLE_SPACE, surface)
            override fun surfaceDestroyed(holder: SurfaceHolder) = appLink.detach(P.ROLE_SPACE)
        })
    }

    /** The app chosen has a space screen: ask it to draw now if the surface is already sized. */
    fun attachIfReady() = appLink.attach(P.ROLE_SPACE, surface)
}
