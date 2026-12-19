package jp.smdlab.puckphone.demo.keyboard

/** Romaji typed so far, turned into hiragana; [pending] is the unfinished end still shown as romaji. */
data class RomajiResult(val kana: String, val pending: String)

/** Romaji to hiragana, as on a phone's QWERTY keyboard (Hepburn and kunrei spellings). */
object Romaji {
    private const val VOWELS = "aiueo"

    private val table: Map<String, String> = buildMap {
        fun row(prefix: String, kana: String) {
            VOWELS.forEachIndexed { i, v -> if (kana[i] != '・') put(prefix + v, kana[i].toString()) }
        }
        row("", "あいうえお")
        row("k", "かきくけこ"); row("g", "がぎぐげご")
        row("s", "さしすせそ"); row("z", "ざじずぜぞ")
        row("t", "たちつてと"); row("d", "だぢづでど")
        row("n", "なにぬねの"); row("h", "はひふへほ")
        row("b", "ばびぶべぼ"); row("p", "ぱぴぷぺぽ")
        row("m", "まみむめも"); row("y", "や・ゆ・よ")
        row("r", "らりるれろ"); row("w", "わ・・・を")
        row("x", "ぁぃぅぇぉ"); row("l", "ぁぃぅぇぉ")
        mapOf("ky" to "き", "gy" to "ぎ", "sy" to "し", "zy" to "じ", "ty" to "ち", "dy" to "ぢ", "ny" to "に",
            "hy" to "ひ", "by" to "び", "py" to "ぴ", "my" to "み", "ry" to "り",
        ).forEach { (p, i) -> put(p + "a", i + "ゃ"); put(p + "u", i + "ゅ"); put(p + "o", i + "ょ") }
        mapOf("sh" to "し", "ch" to "ち", "j" to "じ").forEach { (p, i) ->
            put(p + "a", i + "ゃ"); put(p + "u", i + "ゅ"); put(p + "o", i + "ょ"); put(p + "e", i + "ぇ")
        }
        put("shi", "し"); put("chi", "ち"); put("tsu", "つ"); put("ji", "じ")
        put("fa", "ふぁ"); put("fi", "ふぃ"); put("fu", "ふ"); put("fe", "ふぇ"); put("fo", "ふぉ")
        mapOf("jy" to "じ", "cy" to "ち").forEach { (p, i) -> put(p + "a", i + "ゃ"); put(p + "u", i + "ゅ"); put(p + "o", i + "ょ") }
        put("ca", "か"); put("cu", "く"); put("co", "こ")
        put("wi", "うぃ"); put("we", "うぇ"); put("thi", "てぃ"); put("dhi", "でぃ"); put("tsa", "つぁ")
        put("va", "ゔぁ"); put("vi", "ゔぃ"); put("vu", "ゔ"); put("ve", "ゔぇ"); put("vo", "ゔぉ")
        put("xtu", "っ"); put("ltu", "っ"); put("xtsu", "っ"); put("ltsu", "っ"); put("xwa", "ゎ")
        put("xya", "ゃ"); put("xyu", "ゅ"); put("xyo", "ょ")
        put("n'", "ん")
        put("-", "ー"); put(",", "、"); put(".", "。")
    }
    private val longestKey = table.keys.maxOf { it.length }
    private val prefixes: Set<String> = table.keys.flatMap { k -> (1..k.length).map { k.substring(0, it) } }.toSet()

    /**
     * @param final true when the text is committed (space, enter): a lone n becomes ん and
     *   anything unfinished stays as typed; false while typing: the unfinished end is [RomajiResult.pending].
     */
    fun convert(input: String, final: Boolean): RomajiResult {
        val text = input.lowercase()
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            // "nn": ん. Before a vowel only the first n is ん and the second starts the next syllable
            // ("minna" みんな), as on a phone; at the end while typing it may still become that
            if (text[i] == 'n' && text.getOrNull(i + 1) == 'n') {
                val third = text.getOrNull(i + 2)
                if (third == null && !final) return RomajiResult(out.toString(), text.substring(i))
                out.append('ん')
                i += if (third != null && third in VOWELS) 1 else 2
                continue
            }
            val match = (minOf(longestKey, text.length - i) downTo 1)
                .map { text.substring(i, i + it) }
                .firstOrNull { it in table }
            if (match != null) {
                out.append(table.getValue(match))
                i += match.length
                continue
            }
            val c = text[i]
            val next = text.getOrNull(i + 1)
            when {
                c == 'n' && next != null && next !in VOWELS && next != 'y' -> { out.append('ん'); i++ }
                next != null && c == next && c.isLetter() && c !in VOWELS -> { out.append('っ'); i++ }
                !final && text.substring(i) in prefixes -> return RomajiResult(out.toString(), text.substring(i))
                c == 'n' && final && next == null -> { out.append('ん'); i++ }
                else -> { out.append(c); i++ }
            }
        }
        return RomajiResult(out.toString(), "")
    }
}
