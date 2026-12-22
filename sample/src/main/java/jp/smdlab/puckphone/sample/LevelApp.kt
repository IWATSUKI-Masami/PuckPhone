package jp.smdlab.puckphone.sample

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.TextView
import jp.smdlab.puckphone.sdk.PuckPhoneApp
import jp.smdlab.puckphone.sdk.PuckPhoneAppService
import jp.smdlab.puckphone.sdk.PuckPhonePreviewActivity

/** A spirit level: the bubble on the puck, the angle large in space. Touch the bubble's screen to set zero. */
class LevelApp : PuckPhoneApp {
    private var spaceText: TextView? = null

    /** Kept here, not in the view, which is made again when the screen is. */
    private var zero = Tilt.FLAT

    override fun createScreen(context: Context): View =
        LevelView(context, zero, onZero = { zero = it }, onTilt = { spaceText?.text = it.label })

    override fun createSpaceScreen(context: Context): View = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, SPACE_TEXT_PX)
        setTextColor(Color.rgb(30, 40, 55))
        setBackgroundColor(Color.WHITE)
        text = Tilt.FLAT.label
        spaceText = this
    }

    override fun onSpaceScreenGone() {
        spaceText = null
    }

    private companion object {
        const val SPACE_TEXT_PX = 180f
    }
}

class LevelAppService : PuckPhoneAppService() {
    override val app = LevelApp()
}

class PreviewActivity : PuckPhonePreviewActivity() {
    override val apps = listOf(Entry("水準器") { LevelApp() })
}
