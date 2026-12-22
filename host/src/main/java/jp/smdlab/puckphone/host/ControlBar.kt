package jp.smdlab.puckphone.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The strip shown in the main window in ordinary use: the shown app's name and the few buttons a user needs.
 * An app opened by its own icon ([isSingle]) shows no way to the other apps.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class ControlBar(context: Context, actions: Actions) : LinearLayout(context) {

    class Actions(
        val nextApp: () -> Unit,
        val spaceHere: () -> Unit,
        val patterns: () -> Unit,
        val tools: () -> Unit,
        val close: () -> Unit,
    )

    private val title = TextView(context).apply {
        textSize = 20f
        setTextColor(Color.BLACK)
        setPadding(0, 0, PADDING_PX, 0)
    }
    private val forAllApps: List<View> = listOf(button("Next app", actions.nextApp), button("My patterns", actions.patterns))

    var isSingle = false
        set(value) {
            field = value
            forAllApps.forEach { it.visibility = if (value) View.GONE else View.VISIBLE }
        }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(PADDING_PX, PADDING_PX / 2, PADDING_PX, PADDING_PX / 2)
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = CORNER_PX
        }
        addView(title)
        forAllApps.forEach(::addView)
        addView(button("Space here", actions.spaceHere))
        addView(button("Tools", actions.tools))
        addView(button("Close", actions.close))
    }

    fun showName(name: String) {
        title.text = name
    }

    private fun button(label: String, onClick: () -> Unit) = Button(context).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private companion object {
        const val PADDING_PX = 24
        const val CORNER_PX = 32f
    }
}
