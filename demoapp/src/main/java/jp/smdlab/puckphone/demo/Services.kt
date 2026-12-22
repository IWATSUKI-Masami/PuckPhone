package jp.smdlab.puckphone.demo

import android.content.Context
import android.view.View
import jp.smdlab.puckphone.demo.keyboard.MemoSpaceView
import jp.smdlab.puckphone.demo.keyboard.MemoView
import jp.smdlab.puckphone.demo.keyboard.TextEditor
import jp.smdlab.puckphone.demo.maze.MazeView
import jp.smdlab.puckphone.demo.album.AlbumApp
import jp.smdlab.puckphone.demo.folio.FolioApp
import jp.smdlab.puckphone.demo.video.VideoApp
import jp.smdlab.puckphone.sdk.PuckHost
import jp.smdlab.puckphone.sdk.PuckPhoneApp
import jp.smdlab.puckphone.sdk.PuckPhoneAppService

/** D「パック迷路」: the board on the puck, its walls and ball standing on it in 3D. */
class MazeApp : PuckPhoneApp {
    private var view: MazeView? = null
    private var host: PuckHost? = null

    override fun createScreen(context: Context): View {
        return MazeView(context).also {
            it.host = host
            view = it
        }
    }

    override fun onHost(host: PuckHost?) {
        this.host = host
        view?.host = host
    }

    override fun close() {
        // Called while the host can still be reached: the walls and the ball go with the app
        host?.hideModel()
        view = null
    }
}

/** A「親指キーボードのメモ」: the keyboard on the puck, the text large in space. */
class MemoApp : PuckPhoneApp {
    /**
     * Kept here, so the text stays when a screen is made again (a new size). It lasts as long as
     * the service: switching to another app and back starts a new memo.
     */
    private var editor = TextEditor()
    private var space: MemoSpaceView? = null

    override fun createScreen(context: Context): View = MemoView(context, editor) { changed ->
        editor = changed
        space?.show(changed.display)
    }

    override fun createSpaceScreen(context: Context): View =
        MemoSpaceView(context).also {
            it.show(editor.display)
            space = it
        }

    override fun onSpaceScreenGone() {
        space = null
    }
}

class AlbumAppService : PuckPhoneAppService() {
    override val app by lazy { AlbumApp(this) }
}

class VideoAppService : PuckPhoneAppService() {
    override val app by lazy { VideoApp(this) }
}

class MazeAppService : PuckPhoneAppService() {
    override val app = MazeApp()
}

class MemoAppService : PuckPhoneAppService() {
    override val app = MemoApp()
}

class FolioAppService : PuckPhoneAppService() {
    override val app = FolioApp()
}
