package jp.smdlab.puckphone.demo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import jp.smdlab.puckphone.demo.album.AlbumApp
import jp.smdlab.puckphone.demo.folio.FolioApp
import jp.smdlab.puckphone.demo.video.VideoApp
import jp.smdlab.puckphone.sdk.PuckPhonePreviewActivity

/** The demo's apps on an ordinary phone, without AURA. */
class PreviewActivity : PuckPhonePreviewActivity() {

    override val apps = listOf(
        Entry("パック迷路") { MazeApp() },
        Entry("メモ") { MemoApp() },
        Entry("動画") { VideoApp(it) },
        Entry("アルバム") { AlbumApp(it) },
        Entry("手帳型") { FolioApp() },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // F and C read the device's videos and photos; the services cannot ask, so the preview asks once for all
        val missing = listOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }
}
