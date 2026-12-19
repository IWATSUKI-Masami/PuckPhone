package jp.smdlab.puckphone.demo.keyboard

import kotlin.math.max

/** What a key does. */
sealed interface KeyAction {
    data class Type(val char: Char) : KeyAction
    data object Backspace : KeyAction
    data object Space : KeyAction
    data object Enter : KeyAction
    data object Shift : KeyAction
    data object ToggleKana : KeyAction
}

/** A key of the keyboard; its rectangle is in 0..1 of the keyboard area (x right, y down). */
data class Key(val label: String, val action: KeyAction, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom

    /** 0 inside, else how far the point is from the rectangle. */
    fun distanceTo(x: Float, y: Float): Float {
        val dx = max(max(left - x, 0f), x - right)
        val dy = max(max(top - y, 0f), y - bottom)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}

/** A phone-style QWERTY keyboard sized for the puck's trackpad (the lower part of the screen). */
object KeyboardLayout {
    /** A point farther than this from every key types nothing (in 0..1 of the keyboard area on each axis). */
    private const val SNAP_DISTANCE = 0.06f
    private const val ROW = 0.25f

    val QWERTY: List<Key> = buildList {
        // Edges are counted in twentieths of the width, so neighbouring keys share exactly the same edge
        fun letters(row: String, rowIndex: Int, startTwentieths: Int) = row.forEachIndexed { i, c ->
            val left = (startTwentieths + 2 * i) / 20f
            val right = (startTwentieths + 2 * i + 2) / 20f
            add(Key(c.toString(), KeyAction.Type(c), left, rowIndex * ROW, right, (rowIndex + 1) * ROW))
        }
        fun key(label: String, action: KeyAction, left: Float, right: Float, rowIndex: Int) =
            add(Key(label, action, left, rowIndex * ROW, right, (rowIndex + 1) * ROW))

        letters("qwertyuiop", 0, 0)
        letters("asdfghjkl", 1, 1)
        key("⇧", KeyAction.Shift, 0f, 3 / 20f, 2)
        letters("zxcvbnm", 2, 3)
        key("⌫", KeyAction.Backspace, 17 / 20f, 1f, 2)
        key("あ/A", KeyAction.ToggleKana, 0f, 3 / 20f, 3)
        key("ー", KeyAction.Type('-'), 3 / 20f, 5 / 20f, 3)
        key("space", KeyAction.Space, 5 / 20f, 12 / 20f, 3)
        key("、", KeyAction.Type(','), 12 / 20f, 14 / 20f, 3)
        key("。", KeyAction.Type('.'), 14 / 20f, 16 / 20f, 3)
        key("⏎", KeyAction.Enter, 16 / 20f, 1f, 3)
    }

    /** The key under the point, or the nearest one if the point is just outside every key. */
    fun keyAt(keys: List<Key>, x: Float, y: Float): Key? =
        keys.firstOrNull { it.contains(x, y) }
            ?: keys.minByOrNull { it.distanceTo(x, y) }?.takeIf { it.distanceTo(x, y) <= SNAP_DISTANCE }
}

/**
 * Follows the fingers on the trackpad. As on a phone, a key is typed when the finger lifts, and
 * where it lifts: a thumb can land, see which key it is on, and slide to the right one.
 */
data class KeyTracker(
    val pressed: Map<Int, Key> = emptyMap(),
    private val keys: List<Key> = KeyboardLayout.QWERTY,
) {
    fun down(pointerId: Int, x: Float, y: Float) = track(pointerId, x, y)

    fun move(pointerId: Int, x: Float, y: Float) = track(pointerId, x, y)

    /** The next state and the key typed, if any. */
    fun up(pointerId: Int, x: Float, y: Float): Pair<KeyTracker, Key?> {
        // A finger that did not land on the keyboard (or was cancelled) types nothing
        val typed = if (pointerId in pressed) KeyboardLayout.keyAt(keys, x, y) else null
        return copy(pressed = pressed - pointerId) to typed
    }

    fun cancel() = copy(pressed = emptyMap())

    private fun track(pointerId: Int, x: Float, y: Float): KeyTracker {
        val key = KeyboardLayout.keyAt(keys, x, y)
        return copy(pressed = if (key == null) pressed - pointerId else pressed + (pointerId to key))
    }
}

/** The memo's text: committed text plus the romaji still being typed (kana mode). */
data class TextEditor(
    val committed: String = "",
    val romaji: String = "",
    val kanaMode: Boolean = true,
    val shift: Boolean = false,
) {
    /** What the memo shows: the text, then the converted and unfinished romaji. */
    val display: String
        get() = committed + Romaji.convert(romaji, final = false).let { it.kana + it.pending }

    fun apply(action: KeyAction): TextEditor = when (action) {
        is KeyAction.Type -> type(action.char)
        KeyAction.Backspace -> if (romaji.isNotEmpty()) copy(romaji = romaji.dropLast(1)) else copy(committed = committed.dropLast(1))
        KeyAction.Space -> flush().let { it.copy(committed = it.committed + " ") }
        KeyAction.Enter -> flush().let { it.copy(committed = it.committed + "\n") }
        KeyAction.Shift -> copy(shift = !shift)
        KeyAction.ToggleKana -> flush().copy(kanaMode = !kanaMode, shift = false)
    }

    private fun type(c: Char): TextEditor {
        if (!kanaMode) return copy(committed = committed + if (shift) c.uppercaseChar() else c, shift = false)
        val r = Romaji.convert(romaji + c, final = false)
        return copy(committed = committed + r.kana, romaji = r.pending, shift = false)
    }

    private fun flush(): TextEditor = copy(committed = committed + Romaji.convert(romaji, final = true).kana, romaji = "")
}
