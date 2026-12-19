package jp.smdlab.puckphone.demo.folio

import android.content.Context
import android.view.View
import jp.smdlab.puckphone.demo.PuckPhoneApp

/**
 * 「手帳型ケースの 2 画面」: a cooking book on a folio case. Opened flat, the cover (left page) lists the
 * ingredients and steps and the puck (right page) shows the step to do; half open, the cover shows
 * the step large and the puck is the buttons; closed, nothing. The host tells how far the
 * cover is open; one shared [FolioBook] keeps both screens on the same step.
 */
class FolioApp : PuckPhoneApp {
    val book = FolioBook()

    override fun createScreen(context: Context): View = FolioPuckView(context, book)

    override fun createCoverScreen(context: Context): View = FolioCoverView(context, book)

    override fun onFold(openingDeg: Float) = book.onFold(openingDeg)
}
