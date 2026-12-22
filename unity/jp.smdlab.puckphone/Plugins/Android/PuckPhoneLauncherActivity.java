package jp.smdlab.puckphone.unity;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import java.util.Locale;

/**
 * The app's icon: opens the app on the puck, alone, through PuckPhone (or says that PuckPhone is needed). It runs
 * without Unity, whose player starts in the service's own process. PuckPhoneManifest declares it.
 */
public class PuckPhoneLauncherActivity extends Activity {
    private static final String TAG = "PuckPhoneUnity";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // As in PuckPhoneProtocol.kt of the host
        Intent open = new Intent("jp.smdlab.puckphone.OPEN")
                .setPackage("jp.smdlab.puckphone.host")
                .putExtra("jp.smdlab.puckphone.extra.SERVICE",
                        new ComponentName(this, PuckPhoneUnityService.class).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(open);
            finish();
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "PuckPhone is not installed, or older than 0.2", e);
            tellPuckPhoneIsNeeded();
        }
    }

    private void tellPuckPhoneIsNeeded() {
        boolean isJapanese = Locale.JAPANESE.getLanguage().equals(Locale.getDefault().getLanguage());
        new AlertDialog.Builder(this)
                .setMessage(isJapanese
                        ? "このアプリの表示には PuckPhone 0.2 以上が必要です。PuckPhone を入れてから、もう一度開いてください。"
                        : "This app is shown on the puck by PuckPhone 0.2 or later. Please install PuckPhone, then open the app again.")
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(dialog -> finish())
                .show();
    }
}
