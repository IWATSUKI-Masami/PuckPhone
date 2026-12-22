package jp.smdlab.puckphone.sdk

/**
 * Messages between the PuckPhone host and a PuckPhone app, shared by both.
 * An app written with [PuckPhoneAppService] needs none of it but the service's meta-data names.
 * The host binds the app's service (action [ACTION]) with a Messenger and talks with [android.os.Message]s.
 *
 * An app has a screen on the puck ([ROLE_PUCK]) and may have a second, larger one in space
 * ([ROLE_SPACE]): it declares that one's size in px with the service meta-data [META_SPACE_SCREEN],
 * for example "1280x720". ATTACH, SURFACE_PACKAGE and DETACH carry [KEY_ROLE] (missing = puck).
 * With a folio case, an app may also have a screen on the case's cover ([ROLE_COVER], declared with
 * [META_COVER_SCREEN]), which lies left of the puck when opened; the host tells it how far ([MSG_FOLD]).
 * Touches go to the puck screen; the tilt goes to every screen.
 */
object PuckPhoneProtocol {
    const val ACTION = "jp.smdlab.puckphone.PHONE_APP"

    /**
     * Activity action by which an app's icon asks the host ([HOST_PACKAGE]) to show that app alone:
     * [EXTRA_SERVICE] is its service's flattened component name.
     */
    const val ACTION_OPEN = "jp.smdlab.puckphone.OPEN"
    const val HOST_PACKAGE = "jp.smdlab.puckphone.host"
    const val EXTRA_SERVICE = "jp.smdlab.puckphone.extra.SERVICE"
    /** Meta-data of an icon ([PuckPhoneLauncherActivity] or an alias of it): the class name of the service it opens. */
    const val META_SERVICE = "jp.smdlab.puckphone.SERVICE"

    /** Service meta-data: the space screen's size in px, "<width>x<height>". Absent = no space screen. */
    const val META_SPACE_SCREEN = "jp.smdlab.puckphone.SPACE_SCREEN"
    /** Service meta-data: the folio cover's screen size in px, "<width>x<height>" (portrait). Absent = none. */
    const val META_COVER_SCREEN = "jp.smdlab.puckphone.COVER_SCREEN"

    /**
     * Service meta-data: how the finger is shown over the puck screen. Absent = the host draws a ring;
     * [POINTER_NONE] = not at all (an app played by tilting); [POINTER_HOVER] = the app shows it itself, from
     * ACTION_HOVER_MOVE and ACTION_HOVER_EXIT events that come as [MSG_TOUCH] does.
     */
    const val META_POINTER = "jp.smdlab.puckphone.POINTER"
    const val POINTER_NONE = "none"
    const val POINTER_HOVER = "hover"

    const val ROLE_PUCK = 0
    const val ROLE_SPACE = 1
    const val ROLE_COVER = 2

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

    // app → host requests, sent to the messenger the puck screen's ATTACH came with

    /** app → host: fly the space screen out of the puck to its place in space (the "pop out"). */
    const val MSG_POP_OUT = 6
    /**
     * app → host: show a 3D model (glTF binary, [KEY_MODEL_BYTES], at most [MAX_MODEL_BYTES]), [KEY_MODEL_WHERE]
     * on the puck (standing on its screen, [KEY_MODEL_SIZE_M] tall) or in space (that size).
     * One model at a time; [KEY_MODEL_KEY] names it, so the host can keep it loaded.
     */
    const val MSG_SHOW_MODEL = 7
    /** app → host: take the 3D models away (the shown one and every placed one). */
    const val MSG_HIDE_MODEL = 8
    /**
     * host → app: the folio cover's opening angle, [KEY_OPENING_DEG] (180 opened flat beside the puck,
     * 90 standing up, 0 closed over it). Sent to an app with a cover screen when it is attached and as it changes.
     */
    const val MSG_FOLD = 9
    /**
     * app → host: put a 3D model (glTF binary, [KEY_MODEL_BYTES]) on the puck's screen in the slot [KEY_MODEL_KEY],
     * replacing what was there, at [KEY_X], [KEY_Y], [KEY_Z]: the screen's pixels (x right, y down, z out of the
     * screen). The model is built in the screen's pixels too, its +y up the screen and +z out of it.
     */
    const val MSG_PUT_MODEL = 10
    /** app → host: move the model in the slot [KEY_MODEL_KEY] to [KEY_X], [KEY_Y], [KEY_Z] (as [MSG_PUT_MODEL]). */
    const val MSG_MOVE_MODEL = 11
    /** app → host: the user is done with the app; the host closes, and the app's service with it. */
    const val MSG_CLOSE = 12

    const val WHERE_PUCK = 0
    const val WHERE_SPACE = 1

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
    const val KEY_MODEL_BYTES = "modelBytes"
    const val KEY_MODEL_KEY = "modelKey"
    /** int: [WHERE_PUCK] or [WHERE_SPACE] */
    const val KEY_MODEL_WHERE = "modelWhere"
    /** float: the model's largest side, m */
    const val KEY_MODEL_SIZE_M = "modelSize"
    /** One-way binder calls share about 512 kB per process with everything else in flight; stay well under. */
    const val MAX_MODEL_BYTES = 200_000
    /** float: px on the puck's screen */
    const val KEY_X = "x"
    const val KEY_Y = "y"
    const val KEY_Z = "z"
    /** float: degrees, 0 to 180 */
    const val KEY_OPENING_DEG = "openingDeg"

    /** "1280x720" → (1280, 720); null when absent or malformed. */
    fun parseSize(text: String?): Pair<Int, Int>? {
        val parts = text?.split('x')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
        return if (parts.size == 2 && parts.all { it in 1..MAX_SCREEN_PX }) parts[0] to parts[1] else null
    }

    private const val MAX_SCREEN_PX = 4096
}
