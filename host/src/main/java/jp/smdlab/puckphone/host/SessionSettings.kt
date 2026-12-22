package jp.smdlab.puckphone.host

import androidx.xr.runtime.Config
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionConfigureSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Changes a session's settings, one at a time in the order asked, and never on the main thread: configure() blocks
 * until the session's lock is free, and after a quick pause and resume the lock may be held by the session's own
 * work waiting for the main thread. Called there, neither would ever go on (seen on AURA, xr runtime 1.0.0).
 */
object SessionSettings {
    private val queue = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + queue)

    /** Why the settings could not be changed, or null when they were. */
    suspend fun change(session: Session, edit: (Config) -> Config): String? = withContext(queue) { apply(session, edit) }

    /** The same without waiting, also after the caller has gone: for turning things off. */
    fun changeLater(session: Session, onFailure: (String) -> Unit, edit: (Config) -> Config) {
        scope.launch { apply(session, edit)?.let(onFailure) }
    }

    private fun apply(session: Session, edit: (Config) -> Config): String? {
        val wanted = edit(session.config)
        if (wanted == session.config) return null
        return try {
            session.configure(wanted).let { result -> if (result is SessionConfigureSuccess) null else result.toString() }
        } catch (e: Exception) {
            // Among others IllegalStateException once the session is destroyed
            e.toString()
        }
    }
}
