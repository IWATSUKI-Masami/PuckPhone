package jp.smdlab.puckphone.demo.video

import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.TextView

/** The video, large, on the panel in space; letterboxed to keep its shape, clear around it (no black window). */
class VideoSpaceView(context: Context, private val app: VideoApp) : FrameLayout(context) {

    private val texture = TextureView(context)
    private val message = TextView(context).apply {
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(48, 48, 48, 48)
    }
    private var surface: Surface? = null

    init {
        setBackgroundColor(Color.TRANSPARENT)
        texture.isOpaque = false
        addView(texture, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                surface = Surface(st).also(app.playback::setSurface)
                fit()
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = fit()

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                surface?.let {
                    app.playback.clearSurface(it)
                    it.release()
                }
                surface = null
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        refresh()
    }

    private val listener = ::refresh

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        app.addListener(listener)
        refresh()
    }

    override fun onDetachedFromWindow() {
        app.removeListener(listener)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        message.textSize = h / resources.displayMetrics.scaledDensity * 0.045f
        fit()
    }

    /** Redraws after the player changed (new video, size, error). */
    fun refresh() {
        val p = app.playback
        message.text = app.emptyReason ?: p.error ?: ""
        message.visibility = if (message.text.isEmpty()) GONE else VISIBLE
        fit()
    }

    /** Scales the picture to fit the panel without stretching it. */
    private fun fit() {
        val vw = app.playback.videoWidth.toFloat()
        val vh = app.playback.videoHeight.toFloat()
        val w = width.toFloat()
        val h = height.toFloat()
        if (vw <= 0f || vh <= 0f || w <= 0f || h <= 0f) return
        val scale = minOf(w / vw, h / vh)
        texture.setTransform(Matrix().apply { setScale(vw * scale / w, vh * scale / h, w / 2, h / 2) })
    }
}
