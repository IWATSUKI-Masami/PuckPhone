package jp.smdlab.puckphone.sdk

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** A view that wants the puck's tilt: implement this on a screen's view, or on any view inside it. */
interface GravityListener {
    /** The world's gravity in the puck's screen frame (x right, y down, z out of the screen), m/s². */
    fun onGravity(x: Float, y: Float, z: Float)
}

/**
 * A PuckPhone app: the screen on the puck, and optionally a larger one in space. Both are made by
 * the same object, so they can share the app's state (the memo's text, the game).
 */
interface PuckPhoneApp {
    // Each screen may be made more than once (a new size): make a new view every time, and keep the state here.

    /** The screen on the puck; it gets the trackpad's touches. */
    fun createScreen(context: Context): View

    /** The screen in space, or null for none. Its size is declared in the service's meta-data. */
    fun createSpaceScreen(context: Context): View? = null

    /** The space screen was taken down; drop any reference to it. */
    fun onSpaceScreenGone() = Unit

    /**
     * The screen on a folio case's cover (left of the puck when opened), or null for none. Its size is
     * declared in the service's meta-data [PuckPhoneProtocol.META_COVER_SCREEN].
     */
    fun createCoverScreen(context: Context): View? = null

    /** The cover screen was taken down; drop any reference to it. */
    fun onCoverScreenGone() = Unit

    /** How far the folio cover is open, degrees: 180 flat beside the puck, 90 standing, 0 closed. */
    fun onFold(openingDeg: Float) = Unit

    /**
     * The app is done (its service ends): release players and the like. The space and cover screens are gone by
     * then; the host can still be reached, and goes after it ([onHost] with null).
     */
    fun close() = Unit

    /** The host to ask for space effects, given once the puck screen is made and shown; null when it goes. */
    fun onHost(host: PuckHost?) = Unit
}

/** Where [PuckHost.showModel] shows a model. */
enum class ModelPlace {
    /** Standing on the puck's screen. */
    PUCK,

    /** Where the space screen is. */
    SPACE,
}

/** What an app may ask of the host, beyond drawing its screens. */
interface PuckHost {
    /** Whether models put on the puck are drawn there (the app's own preview has no 3D). */
    val drawsPuckModels: Boolean
        get() = true

    /** Fly the space screen out of the puck to its place in space. */
    fun popOut()

    /**
     * Show a 3D model (glTF binary) on the puck, standing on its screen, or in space.
     * @param key names the model, so the host can keep it loaded
     * @param glb at most [PuckPhoneProtocol.MAX_MODEL_BYTES]; a larger one is logged and not shown
     * @param sizeM the model's largest side, m: 0.01 to 3
     */
    fun showModel(key: String, glb: ByteArray, where: ModelPlace, sizeM: Float)

    /** Takes every 3D model away (the shown one and the placed ones). */
    fun hideModel()

    /**
     * Puts a 3D model on the puck's screen in the slot [key] (replacing what was there), at ([x], [y]) in the
     * screen's pixels and [z] px out of it. The model is built in the screen's pixels, +y up the screen, +z out.
     * The host takes 8 slots, keys of 1 to 64 characters and places within 8192 px; it logs and drops the rest.
     */
    fun putModel(key: String, glb: ByteArray, x: Float, y: Float, z: Float)

    /** Moves the model in the slot [key] (as [putModel]). */
    fun moveModel(key: String, x: Float, y: Float, z: Float)

    /** Ends the app, as the user asked in it: PuckPhone closes, and [PuckPhoneApp.close] is called. */
    fun closeApp()
}

/** Hands the tilt to every [GravityListener] in this view and the views inside it. */
internal fun View.dispatchGravity(x: Float, y: Float, z: Float) {
    (this as? GravityListener)?.onGravity(x, y, z)
    if (this is ViewGroup) for (i in childCount - 1 downTo 0) getChildAt(i)?.dispatchGravity(x, y, z)
}
