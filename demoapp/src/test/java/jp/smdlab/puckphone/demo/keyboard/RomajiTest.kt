package jp.smdlab.puckphone.demo.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class RomajiTest {

    private fun kana(input: String) = Romaji.convert(input, final = true).kana

    @Test
    fun `vowels and plain syllables`() {
        assertEquals("あいうえお", kana("aiueo"))
        assertEquals("かきくけこ", kana("kakikukeko"))
        assertEquals("こんにちは", kana("konnnitiha"))
    }

    @Test
    fun `alternative spellings`() {
        assertEquals("しちつふじ", kana("shichitsufuji"))
        assertEquals("しちつふじ", kana("sitituhuzi"))
    }

    @Test
    fun `contracted sounds`() {
        assertEquals("きょうと", kana("kyouto"))
        assertEquals("しゃしん", kana("shasinn"))
        assertEquals("ちゃ", kana("cha"))
    }

    @Test
    fun `a doubled consonant becomes a small tsu`() {
        assertEquals("がっこう", kana("gakkou"))
        assertEquals("まって", kana("matte"))
    }

    @Test
    fun `n before a consonant is n, and nn is n`() {
        assertEquals("かんじ", kana("kanji"))
        assertEquals("ほんや", kana("honnya"))
        assertEquals("ほにゃ", kana("honya"))
    }

    @Test
    fun `nn before a vowel is n followed by the n syllable`() {
        assertEquals("みんな", kana("minna"))
        assertEquals("こんにちわ", kana("konnichiwa"))
        assertEquals("かんない", kana("kannai"))
    }

    @Test
    fun `more spellings for small kana and foreign sounds`() {
        assertEquals("っ", kana("xtsu"))
        assertEquals("じゃ", kana("jya"))
        assertEquals("てぃ", kana("thi"))
        assertEquals("うぃ", kana("wi"))
    }

    @Test
    fun `an unfinished syllable stays as romaji while typing`() {
        val r = Romaji.convert("kak", final = false)
        assertEquals("か", r.kana)
        assertEquals("k", r.pending)
    }

    @Test
    fun `a lone n at the end becomes n only when finished`() {
        assertEquals("n", Romaji.convert("kan", final = false).pending)
        assertEquals("かん", kana("kan"))
    }

    @Test
    fun `long vowel mark and punctuation`() {
        assertEquals("らーめん、たべた。", kana("ra-menn,tabeta."))
    }
}
