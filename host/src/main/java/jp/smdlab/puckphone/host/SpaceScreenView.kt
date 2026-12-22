package jp.smdlab.puckphone.host

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import jp.smdlab.puckphone.host.PuckPhoneProtocol as P

/**
 * A screen that a PuckPhone app may draw besides the puck screen: the large one in space (the memo's
 * text, a video), or the folio cover's ([P.ROLE_COVER]). It fills its panel; when the panel is resized
 * for another app, the app is asked again at the new size.
 */
class SpaceScreenView(
    context: Context,
    private val appLink: PhoneAppConnection,
    private val role: Int = P.ROLE_SPACE,
) : FrameLayout(context) {

    private val surface = SurfaceView(context)
    /** The pad's events landing here, as its pointer moved here: true when taken for the puck screen. */
    var onPadHere: (MotionEvent) -> Boolean = { false }

    init {
        setBackgroundColor(EMPTY_SCREEN)
        // Not opaque: an opaque SurfaceView keeps a black layer behind the app's screen, which shows wherever the app
        // leaves it clear (the black window around a video or a photo, in recordings and over the puck)
        surface.holder.setFormat(PixelFormat.TRANSLUCENT)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                appLink.attach(role, surface)
            override fun surfaceDestroyed(holder: SurfaceHolder) = appLink.detach(role)
        })
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = onPadHere(event) || super.dispatchTouchEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        onPadHere(event) || super.dispatchGenericMotionEvent(event)

    /** The app chosen has this screen: ask it to draw now if the surface is already sized. */
    fun attachIfReady() = appLink.attach(role, surface)
}
