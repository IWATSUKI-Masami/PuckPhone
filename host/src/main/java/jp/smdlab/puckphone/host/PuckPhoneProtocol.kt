package jp.smdlab.puckphone.host

/**
 * Messages between the PuckPhone host and a PuckPhone app (spike version; later a shared SDK).
 * The host binds the app's service (action [ACTION]) with a Messenger and talks with [android.os.Message]s.
 */
object PuckPhoneProtocol {
    const val ACTION = "jp.smdlab.puckphone.PHONE_APP"

    /** host → app: data = host token (binder), display id, width, height (px). replyTo = host messenger. */
    const val MSG_ATTACH = 1
    /** app → host: data = surface package. */
    const val MSG_SURFACE_PACKAGE = 2
    /** host → app: data = motion event in the app's pixels (touchscreen source). */
    const val MSG_TOUCH = 3
    /** host → app: the screen goes away. */
    const val MSG_DETACH = 4

    const val KEY_HOST_TOKEN = "hostToken"
    const val KEY_DISPLAY_ID = "displayId"
    const val KEY_WIDTH = "width"
    const val KEY_HEIGHT = "height"
    const val KEY_SURFACE_PACKAGE = "surfacePackage"
    const val KEY_EVENT = "event"
}
