package jp.smdlab.puckphone.sdk

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import jp.smdlab.puckphone.sdk.PuckPhoneProtocol as P

/**
 * The app's icon: opens the app on the puck, alone, through PuckPhone (or says that PuckPhone is needed).
 * Declare it in the manifest as the launcher activity. An app package with several PuckPhone services names each
 * one's with the meta-data [P.META_SERVICE] on an activity-alias; without it, the first service is opened.
 */
class PuckPhoneLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = serviceToOpen(namedService(), packageName, ownServices())
        if (service == null) {
            Log.e(TAG, "no PuckPhone service to open for ${intent.component}")
            return tell(R.string.puckphone_no_service)
        }
        val open = Intent(P.ACTION_OPEN)
            .setPackage(P.HOST_PACKAGE)
            .putExtra(P.EXTRA_SERVICE, ComponentName(packageName, service).flattenToString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(open)
            finish()
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "PuckPhone is not installed, or older than 0.2", e)
            tell(R.string.puckphone_needed)
        }
    }

    /** From the icon pressed: an activity-alias keeps its own name in the intent only. */
    private fun namedService(): String? {
        val icon = intent.component ?: componentName
        return try {
            packageManager.getActivityInfo(icon, PackageManager.GET_META_DATA).metaData?.getString(P.META_SERVICE)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "no activity $icon", e)
            null
        }
    }

    private fun ownServices(): List<String> =
        packageManager.queryIntentServices(Intent(P.ACTION).setPackage(packageName), 0).mapNotNull { it.serviceInfo?.name }.sorted()

    private fun tell(message: Int) {
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { finish() }
            .show()
    }
}

/**
 * The class name of the service to open: the one [named], else the first. ".Name" is in [packageName], or, as the
 * application id may differ from the classes' package (a ".debug" suffix), the only service ending so.
 */
internal fun serviceToOpen(named: String?, packageName: String, services: List<String>): String? {
    if (named == null) return services.firstOrNull()
    if (!named.startsWith('.')) return named.takeIf { it in services }
    return (packageName + named).takeIf { it in services } ?: services.singleOrNull { it.endsWith(named) }
}
