package jp.smdlab.puckphone.host

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * The films with a pattern over the whole face (tools/film_patterns.py), which the system itself tracks as images.
 * Each image shows a frame of 60 x 133 mm; every size of film shows the middle of it, so one image serves them all.
 */
enum class FilmPattern(val label: String, val file: String) {
    STARRY("星空柄", "starry.png"),
    TERRAZZO("テラゾー柄", "terrazzo.png");

    companion object {
        const val IMAGE_WIDTH_M = 0.060f

        /**
         * The face's axes (x right, y down, z into the puck, as [PuckFilm]'s) in a tracked image's
         * (x right, y out of it, z towards its bottom).
         */
        private val FACE_TO_IMAGE = Rigid(doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, -1.0, 0.0, 1.0, 0.0), DoubleArray(3))

        fun faceToWorld(imageToWorld: Rigid): Rigid = imageToWorld * FACE_TO_IMAGE

        /** An image as the system takes it: ARGB_8888, at its own size. */
        fun asIs() = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
    }
}
