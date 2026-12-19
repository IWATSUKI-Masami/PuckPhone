package jp.smdlab.puckphone.demo

/**
 * Messages between the PuckPhone host and a PuckPhone app (spike version; later a shared SDK).
 * The host binds the app's service (action [ACTION]) with a Messenger and talks with [android.os.Message]s.
 *
 * An app has a screen on the puck ([ROLE_PUCK]) and may have a second, larger one in space
 * ([ROLE_SPACE]): it declares that one's size in px with the service meta-data [META_SPACE_SCREEN],
 * for example "1280x720". ATTACH, SURFACE_PACKAGE and DETACH carry [KEY_ROLE] (missing = puck).
 * Touches go to the puck screen; the tilt goes to both.
 */
object PuckPhoneProtocol {
    const val ACTION = "jp.smdlab.puckphone.PHONE_APP"
    /** Service meta-data: the space screen's size in px, "<width>x<height>". Absent = no space screen. */
    const val META_SPACE_SCREEN = "jp.smdlab.puckphone.SPACE_SCREEN"

    const val ROLE_PUCK = 0
    const val ROLE_SPACE = 1

    /** host → app: data = host token (binder), display id, width, height (px). replyTo = host messenger. */
    const val MSG_ATTACH = 1
    /** app → host: data = surface package. */
    const val MSG_SURFACE_PACKAGE = 2
    /** host → app: data = motion event in the app's pixels (touchscreen source). */
    const val MSG_TOUCH = 3
    /** host → app: the screen goes away. */
    const val MSG_DETACH = 4
    /**
     * host → app: the world's gravity in the puck's screen frame (x right, y down the screen,
     * z out of the screen toward the eyes), m/s², about 9.81 long. Sent while the puck's pose is known.
     */
    const val MSG_GRAVITY = 5

    const val KEY_HOST_TOKEN = "hostToken"
    const val KEY_DISPLAY_ID = "displayId"
    const val KEY_WIDTH = "width"
    const val KEY_HEIGHT = "height"
    const val KEY_SURFACE_PACKAGE = "surfacePackage"
    const val KEY_EVENT = "event"
    /** float[3]: x, y, z */
    const val KEY_GRAVITY = "gravity"
    /** int: [ROLE_PUCK] or [ROLE_SPACE] */
    const val KEY_ROLE = "role"

    /** "1280x720" → (1280, 720); null when absent or malformed. */
    fun parseSize(text: String?): Pair<Int, Int>? {
        val parts = text?.split('x')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
        return if (parts.size == 2 && parts.all { it in 1..MAX_SCREEN_PX }) parts[0] to parts[1] else null
    }

    private const val MAX_SCREEN_PX = 4096
}
