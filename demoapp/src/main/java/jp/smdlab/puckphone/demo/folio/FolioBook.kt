package jp.smdlab.puckphone.demo.folio

/** How the folio case is held, from the cover's opening angle. */
enum class Posture {
    /** Closed over the puck: nothing to show. */
    CLOSED,

    /**
     * Half open (a book held open, or the case stood on its edge): the cover shows the step large,
     * the puck is the buttons.
     */
    STAND,

    /** Opened flat like a book: two pages, the list on the cover and the step on the puck. */
    OPEN;

    companion object {
        /**
         * The posture at [openingDeg], given the one before: a boundary is crossed only
         * [HYSTERESIS_DEG] past it, so a hand's wobble at the boundary does not flicker the screens.
         */
        fun at(openingDeg: Float, previous: Posture): Posture {
            val closedBelow = CLOSED_BELOW_DEG + if (previous == CLOSED) HYSTERESIS_DEG else -HYSTERESIS_DEG
            val openFrom = OPEN_FROM_DEG + if (previous == OPEN) -HYSTERESIS_DEG else HYSTERESIS_DEG
            return when {
                openingDeg < closedBelow -> CLOSED
                openingDeg >= openFrom -> OPEN
                else -> STAND
            }
        }

        const val CLOSED_BELOW_DEG = 25f
        const val OPEN_FROM_DEG = 145f
        const val HYSTERESIS_DEG = 5f
    }
}

/** A recipe: what goes in, and the steps. */
data class Recipe(val title: String, val serves: String, val ingredients: List<String>, val steps: List<Step>) {
    data class Step(val title: String, val text: String, val minutes: Int)

    init {
        require(steps.isNotEmpty()) { "a recipe needs steps" }
    }
}

/**
 * The folio demo's state, shared by the cover's screen and the puck's: which step is shown, and the
 * posture. Changes are told to the listeners (the screens redraw). Main thread only.
 */
class FolioBook(val recipe: Recipe = NIKUJAGA) {

    var step = 0
        private set
    var posture = Posture.OPEN
        private set
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) {
        listeners += l
    }

    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    val isFirst get() = step == 0
    val isLast get() = step == recipe.steps.lastIndex
    val current get() = recipe.steps[step]

    /** Moves by [delta] steps, stopping at the first and the last. */
    fun move(delta: Int) {
        val to = (step + delta).coerceIn(0, recipe.steps.lastIndex)
        if (to == step) return
        step = to
        changed()
    }

    fun onFold(openingDeg: Float) {
        val to = Posture.at(openingDeg, posture)
        if (to == posture) return
        posture = to
        changed()
    }

    private fun changed() = listeners.toList().forEach { it() }

    companion object {
        val NIKUJAGA = Recipe(
            title = "肉じゃが",
            serves = "4 人分",
            ingredients = listOf(
                "じゃがいも 4 個", "牛こま切れ肉 200 g", "玉ねぎ 1 個", "にんじん 1 本", "しらたき 1 袋",
                "だし 400 ml", "砂糖 大さじ 2", "みりん 大さじ 3", "しょうゆ 大さじ 3",
            ),
            steps = listOf(
                Recipe.Step("下ごしらえ", "じゃがいもは 4 つに切って水にさらす。玉ねぎはくし形、にんじんは乱切り。しらたきは下ゆでして食べやすく切る。", 10),
                Recipe.Step("肉を炒める", "鍋に油を熱し、牛肉を色が変わるまで炒める。", 3),
                Recipe.Step("野菜を炒める", "じゃがいも、にんじん、玉ねぎを加え、油がなじむまで炒める。", 3),
                Recipe.Step("煮る", "だしを加え、煮立ったらアクを取る。落としぶたをして中火で 10 分。", 10),
                Recipe.Step("味をつける", "砂糖とみりんを入れて 5 分。しょうゆとしらたきを入れて、さらに 10 分煮る。", 15),
                Recipe.Step("仕上げ", "火を止めて、そのまま 10 分おいて味を含ませる。", 10),
            ),
        )
    }
}
