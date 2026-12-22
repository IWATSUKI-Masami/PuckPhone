package jp.smdlab.puckphone.demo.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View

/**
 * A「親指キーボードのメモ」: the memo on top, a phone keyboard below. The keyboard sits on the lower
 * part of the trackpad, so the thumbs type on the puck itself; a key is typed when the finger lifts.
 */
class MemoView(
    context: Context,
    private var editor: TextEditor = TextEditor(),
    /** Called with the new text state after each typed key. */
    private val onChange: (TextEditor) -> Unit = {},
) : View(context) {

    private var tracker = KeyTracker()
    /** The key under the finger before it presses: the one a press would type. */
    private var aimed: Key? = null
    private val keys = KeyboardLayout.QWERTY

    private val keyboard = RectF()
    private val memo = RectF()

    private val memoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(25, 30, 40) }
    private val hintPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(150, 160, 175) }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val keyDownPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 120, 255) }
    private val keyOnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(190, 215, 255) }
    private val aimedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 205, 70) }
    private val boardPaint = Paint().apply { color = Color.rgb(210, 215, 222) }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(25, 30, 40)
        textAlign = Paint.Align.CENTER
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 120, 255) }
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }

    init {
        setBackgroundColor(Color.rgb(248, 249, 251))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        keyboard.set(0f, h * (1 - KEYBOARD_FRACTION), w.toFloat(), h.toFloat())
        val pad = w * 0.05f
        memo.set(pad, pad, w - pad, keyboard.top - pad)
        memoPaint.textSize = w * 0.07f
        hintPaint.textSize = w * 0.05f
        labelPaint.textSize = keyboard.height() / 4 * 0.42f
        bubbleTextPaint.textSize = labelPaint.textSize * 1.8f
    }

    override fun onDraw(canvas: Canvas) {
        drawMemo(canvas)
        canvas.drawRect(keyboard, boardPaint)
        val pressed = tracker.pressed.values.toSet()
        for (k in keys) drawKey(canvas, k, k in pressed)
        // The key under each thumb, shown large above it: the thumb itself hides the key
        for (k in pressed) drawBubble(canvas, k, isDown = true)
        if (pressed.isEmpty()) aimed?.let { drawBubble(canvas, it, isDown = false) }
    }

    private fun drawMemo(canvas: Canvas) {
        val text = editor.display
        if (text.isEmpty()) {
            canvas.drawText("下のキーボードで入力（あ/A で英字）", memo.left, memo.top + hintPaint.textSize, hintPaint)
            return
        }
        val layout = StaticLayout.Builder.obtain(text + "▏", 0, text.length + 1, memoPaint, memo.width().toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()
        canvas.save()
        canvas.clipRect(memo)
        // Keep the end of the text (where the caret is) in view
        val overflow = (layout.height - memo.height()).coerceAtLeast(0f)
        canvas.translate(memo.left, memo.top - overflow)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawKey(canvas: Canvas, k: Key, isDown: Boolean) {
        val r = keyRect(k)
        val isOn = (k.action == KeyAction.Shift && editor.shift) || (k.action == KeyAction.ToggleKana && !editor.kanaMode)
        val paint = when {
            isDown -> keyDownPaint
            k == aimed -> aimedPaint
            isOn -> keyOnPaint
            else -> keyPaint
        }
        canvas.drawRoundRect(r, r.height() * 0.15f, r.height() * 0.15f, paint)
        labelPaint.color = if (isDown) Color.WHITE else Color.rgb(25, 30, 40)
        canvas.drawText(label(k), r.centerX(), r.centerY() + labelPaint.textSize * 0.35f, labelPaint)
    }

    private fun drawBubble(canvas: Canvas, k: Key, isDown: Boolean) {
        if (k.action == KeyAction.Space) return
        val r = keyRect(k)
        val w = r.width() * 1.4f
        val h = r.height() * 1.3f
        // Kept on the screen: the backspace is at its edge
        val left = (r.centerX() - w / 2).coerceIn(0f, width - w)
        val bubble = RectF(left, r.top - h - r.height() * 0.1f, left + w, r.top - r.height() * 0.1f)
        canvas.drawRoundRect(bubble, w * 0.2f, w * 0.2f, if (isDown) bubblePaint else aimedPaint)
        bubbleTextPaint.color = if (isDown) Color.WHITE else Color.rgb(25, 30, 40)
        canvas.drawText(label(k), bubble.centerX(), bubble.centerY() + bubbleTextPaint.textSize * 0.35f, bubbleTextPaint)
    }

    private fun label(k: Key): String = when {
        k.action is KeyAction.Type && k.label.length == 1 && k.label[0].isLetter() && editor.shift && !editor.kanaMode ->
            k.label.uppercase()
        k.action == KeyAction.ToggleKana -> if (editor.kanaMode) "あ" else "A"
        else -> k.label
    }

    private fun keyRect(k: Key): RectF {
        val gap = keyboard.width() * KEY_GAP
        return RectF(
            keyboard.left + k.left * keyboard.width() + gap,
            keyboard.top + k.top * keyboard.height() + gap,
            keyboard.left + k.right * keyboard.width() - gap,
            keyboard.top + k.bottom * keyboard.height() - gap,
        )
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val key = if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) null
        else KeyboardLayout.keyAt(keys, nx(event.x), ny(event.y))
        if (key != aimed) {
            aimed = key
            invalidate()
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = event.actionIndex
        val id = event.getPointerId(i)
        aimed = null // shown again by the hover after the press
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN ->
                tracker = tracker.down(id, nx(event.getX(i)), ny(event.getY(i)))
            MotionEvent.ACTION_MOVE -> for (p in 0 until event.pointerCount) {
                tracker = tracker.move(event.getPointerId(p), nx(event.getX(p)), ny(event.getY(p)))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val (next, typed) = tracker.up(id, nx(event.getX(i)), ny(event.getY(i)))
                tracker = next
                if (typed != null) {
                    editor = editor.apply(typed.action)
                    onChange(editor)
                }
            }
            MotionEvent.ACTION_CANCEL -> tracker = tracker.cancel()
        }
        invalidate()
        return true
    }

    /** Pixels to 0..1 of the keyboard area (outside the keyboard gives values out of 0..1). */
    private fun nx(x: Float) = (x - keyboard.left) / keyboard.width()

    private fun ny(y: Float) = (y - keyboard.top) / keyboard.height()

    private companion object {
        /** The keyboard takes the lower part of the screen, as on a phone. */
        const val KEYBOARD_FRACTION = 0.5f
        const val KEY_GAP = 0.006f
    }
}
