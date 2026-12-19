package jp.smdlab.puckphone.demo

import android.content.Context
import android.view.View
import jp.smdlab.puckphone.demo.keyboard.MemoView
import jp.smdlab.puckphone.demo.maze.MazeView

/** D「パック迷路」 as a PuckPhone app. */
class MazeAppService : PuckPhoneAppService() {
    override fun createScreen(context: Context): View = MazeView(context)
}

/** A「親指キーボードのメモ」 as a PuckPhone app. */
class MemoAppService : PuckPhoneAppService() {
    override fun createScreen(context: Context): View = MemoView(context)
}
