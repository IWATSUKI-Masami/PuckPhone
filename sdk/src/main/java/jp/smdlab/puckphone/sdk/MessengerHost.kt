package jp.smdlab.puckphone.sdk

import android.os.Bundle
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.TransactionTooLargeException
import android.util.Log
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P

internal const val TAG = "PuckPhoneSdk"

/** [PuckHost] over the messenger the host attached the puck screen with. */
internal class MessengerHost(private val host: Messenger) : PuckHost {
    override fun popOut() = send(Message.obtain(null, P.MSG_POP_OUT))

    override fun showModel(key: String, glb: ByteArray, where: ModelPlace, sizeM: Float) {
        if (isTooLarge(key, glb)) return
        send(Message.obtain(null, P.MSG_SHOW_MODEL).apply {
            data = Bundle().apply {
                putString(P.KEY_MODEL_KEY, key)
                putByteArray(P.KEY_MODEL_BYTES, glb)
                putInt(P.KEY_MODEL_WHERE, if (where == ModelPlace.PUCK) P.WHERE_PUCK else P.WHERE_SPACE)
                putFloat(P.KEY_MODEL_SIZE_M, sizeM)
            }
        })
    }

    override fun hideModel() = send(Message.obtain(null, P.MSG_HIDE_MODEL))

    override fun putModel(key: String, glb: ByteArray, x: Float, y: Float, z: Float) {
        if (isTooLarge(key, glb)) return
        send(Message.obtain(null, P.MSG_PUT_MODEL).apply {
            data = place(key, x, y, z).apply { putByteArray(P.KEY_MODEL_BYTES, glb) }
        })
    }

    override fun moveModel(key: String, x: Float, y: Float, z: Float) =
        send(Message.obtain(null, P.MSG_MOVE_MODEL).apply { data = place(key, x, y, z) })

    override fun closeApp() = send(Message.obtain(null, P.MSG_CLOSE))

    private fun isTooLarge(key: String, glb: ByteArray): Boolean {
        val isTooLarge = glb.size > P.MAX_MODEL_BYTES
        if (isTooLarge) Log.w(TAG, "model $key is ${glb.size} bytes, over ${P.MAX_MODEL_BYTES}: not sent")
        return isTooLarge
    }

    private fun place(key: String, x: Float, y: Float, z: Float) = Bundle().apply {
        putString(P.KEY_MODEL_KEY, key)
        putFloat(P.KEY_X, x)
        putFloat(P.KEY_Y, y)
        putFloat(P.KEY_Z, z)
    }

    private fun send(msg: Message) {
        try {
            host.send(msg)
        } catch (e: TransactionTooLargeException) {
            Log.w(TAG, "message ${msg.what} too large for the binder", e)
        } catch (e: RemoteException) {
            Log.w(TAG, "host gone", e)
        }
    }
}
