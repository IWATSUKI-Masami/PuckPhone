package jp.smdlab.puckphone.unity;

import android.app.Service;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;
import android.view.Display;
import android.view.MotionEvent;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.unity3d.player.IUnityPlayerLifecycleEvents;
import com.unity3d.player.UnityPlayerForActivityOrService;

import java.util.Arrays;

/**
 * The Unity app's side of the PuckPhone protocol: runs the Unity player in a service, without an activity, and
 * draws it into the host's windows. Unity's display 1 is the screen on the puck, display 2 the one in space and
 * display 3 the one on the folio case's cover.
 *
 * It runs in a process of its own (see the manifest PuckPhoneManifest writes), as Unity ends its process when it
 * is destroyed and one process can hold only one player.
 */
public class PuckPhoneUnityService extends Service implements IUnityPlayerLifecycleEvents {
    private static final String TAG = "PuckPhoneUnity";

    // The protocol, as in PuckPhoneProtocol.kt of the host
    private static final String HOST_PACKAGE = "jp.smdlab.puckphone.host";
    private static final int MSG_ATTACH = 1;
    private static final int MSG_SURFACE_PACKAGE = 2;
    private static final int MSG_TOUCH = 3;
    private static final int MSG_DETACH = 4;
    private static final int MSG_GRAVITY = 5;
    private static final int MSG_POP_OUT = 6;
    private static final int MSG_SHOW_MODEL = 7;
    private static final int MSG_HIDE_MODEL = 8;
    private static final int MSG_FOLD = 9;
    private static final int MSG_PUT_MODEL = 10;
    private static final int MSG_MOVE_MODEL = 11;
    private static final int MSG_CLOSE = 12;
    /** The screens; Unity's display of each has the same index. */
    private static final int ROLE_PUCK = 0;
    private static final int ROLE_SPACE = 1;
    private static final int ROLE_COVER = 2;

    // What the host told last, read by Unity's main thread each frame: as in PuckPhoneApp.cs
    private static final int GRAVITY = 0; // and 1, 2
    private static final int SHOWN = 2; // + role: 3 space, 4 cover; 1 or 0
    private static final int OPENING = 5; // the folio cover's, degrees; NaN = not told
    private static final int HOVER = 6; // and 7: the finger over the puck screen, px; NaN = none
    private static final float NONE = Float.NaN;
    private static volatile float[] state = {0f, 0f, 0f, 0f, 0f, NONE, NONE, NONE};
    private static volatile Messenger puckHost;

    /** Who attached a screen, and is PuckPhone; -1 = nobody yet. */
    private int hostUid = Process.INVALID_UID;
    private UnityPlayerForActivityOrService player;
    /** By role. */
    private final SurfaceControlViewHost[] windows = new SurfaceControlViewHost[3];
    /** By role (none for the puck): the window's view now, so a late callback of an older one is not taken for it. */
    private final SurfaceView[] surfaces = new SurfaceView[3];

    private final Messenger messenger = new Messenger(new Handler(Looper.getMainLooper(), this::onMessage));

    // --- called from C# (PuckPhoneApp.cs) ---

    public static float[] readState() {
        return state;
    }

    /** Asks the host to fly the space screen out of the puck. */
    public static void popOut() {
        send(MSG_POP_OUT, null);
    }

    /** where: 0 on the puck, 1 in space. */
    public static void showModel(String key, byte[] glb, int where, float sizeM) {
        Bundle data = new Bundle();
        data.putString("modelKey", key);
        data.putByteArray("modelBytes", glb);
        data.putInt("modelWhere", where);
        data.putFloat("modelSize", sizeM);
        send(MSG_SHOW_MODEL, data);
    }

    public static void hideModel() {
        send(MSG_HIDE_MODEL, null);
    }

    public static void putModel(String key, byte[] glb, float x, float y, float z) {
        Bundle data = place(key, x, y, z);
        data.putByteArray("modelBytes", glb);
        send(MSG_PUT_MODEL, data);
    }

    public static void moveModel(String key, float x, float y, float z) {
        send(MSG_MOVE_MODEL, place(key, x, y, z));
    }

    /** The user is done with the app: the host closes, and this service with it. */
    public static void close() {
        send(MSG_CLOSE, null);
    }

    private static Bundle place(String key, float x, float y, float z) {
        Bundle data = new Bundle();
        data.putString("modelKey", key);
        data.putFloat("x", x);
        data.putFloat("y", y);
        data.putFloat("z", z);
        return data;
    }

    private static void send(int what, Bundle data) {
        Messenger host = puckHost;
        if (host == null) {
            Log.w(TAG, "message " + what + ": no host yet");
            return;
        }
        Message message = Message.obtain(null, what);
        if (data != null) message.setData(data);
        try {
            host.send(message);
        } catch (RemoteException e) {
            Log.w(TAG, "message " + what + " not sent", e);
        }
    }

    // --- the service ---

    @Override
    public IBinder onBind(Intent intent) {
        Log.i(TAG, "bound, pid " + Process.myPid());
        return messenger.getBinder();
    }

    @Override
    public void onDestroy() {
        // The player's process ends below, with no word to the app: its models would stay
        if (puckHost != null) hideModel();
        detach(ROLE_COVER);
        detach(ROLE_SPACE);
        detach(ROLE_PUCK);
        if (player != null) player.destroy(); // ends this process
        super.onDestroy();
    }

    @Override
    public void onUnityPlayerUnloaded() {
        Log.i(TAG, "player unloaded");
    }

    @Override
    public void onUnityPlayerQuitted() {
        Log.i(TAG, "player quit");
    }

    /**
     * Any app can bind the service, as it is exported; only PuckPhone is given the screens. As HostGate.kt of the
     * Android SDK: the system tells who sent a message, and only one installed app can have PuckPhone's package name.
     */
    private boolean isFromPuckPhone(Message msg) {
        if (msg.sendingUid == Process.INVALID_UID) return false;
        if (msg.what != MSG_ATTACH) return msg.sendingUid == hostUid;
        String[] packages = getPackageManager().getPackagesForUid(msg.sendingUid);
        if (packages == null || !Arrays.asList(packages).contains(HOST_PACKAGE)) {
            Log.w(TAG, "attach: refused, uid " + msg.sendingUid + " is not " + HOST_PACKAGE);
            return false;
        }
        hostUid = msg.sendingUid;
        return true;
    }

    private boolean onMessage(Message msg) {
        if (!isFromPuckPhone(msg)) return true;
        switch (msg.what) {
            case MSG_ATTACH:
                attach(msg.getData(), msg.replyTo);
                return true;
            case MSG_TOUCH:
                touch(msg.getData());
                return true;
            case MSG_GRAVITY:
                float[] g = msg.getData().getFloatArray("gravity");
                if (g != null && g.length == 3) tell(GRAVITY, g);
                return true;
            case MSG_FOLD:
                tell(OPENING, msg.getData().getFloat("openingDeg", NONE));
                return true;
            case MSG_DETACH:
                detach(msg.getData().getInt("role", ROLE_PUCK));
                return true;
            default:
                return false;
        }
    }

    /** Always a new array, so the reader never sees a half-written one. */
    private static void tell(int at, float... values) {
        float[] next = state.clone();
        System.arraycopy(values, 0, next, at, values.length);
        state = next;
    }

    private void attach(Bundle data, Messenger replyTo) {
        int role = data.getInt("role", ROLE_PUCK);
        IBinder hostToken = data.getBinder("hostToken");
        Display display = getSystemService(DisplayManager.class).getDisplay(data.getInt("displayId"));
        int width = data.getInt("width");
        int height = data.getInt("height");
        if (hostToken == null || display == null || replyTo == null || width <= 0 || height <= 0) {
            Log.w(TAG, "attach: bad request role=" + role + " display=" + display + " size=" + width + "x" + height);
            return;
        }
        if (role < ROLE_PUCK || role > ROLE_COVER) {
            Log.w(TAG, "attach: no screen for role " + role);
            return;
        }
        detach(role);
        long start = System.nanoTime();
        startPlayer();
        View view = role == ROLE_PUCK ? puckView() : displayView(role);
        SurfaceControlViewHost window = new SurfaceControlViewHost(this, display, hostToken);
        window.setView(view, width, height);
        windows[role] = window;
        if (role == ROLE_PUCK) {
            puckHost = replyTo;
            player.onStart();
            player.onResume();
            // The window is inside the host's, so it never gets the focus Unity waits for
            player.windowFocusChanged(true);
        }
        Message reply = Message.obtain(null, MSG_SURFACE_PACKAGE);
        Bundle out = new Bundle();
        out.putParcelable("surfacePackage", window.getSurfacePackage());
        out.putInt("role", role);
        reply.setData(out);
        try {
            replyTo.send(reply);
        } catch (RemoteException e) {
            Log.w(TAG, "attach: the host is gone", e);
            detach(role);
            return;
        }
        Log.i(TAG, "attached role " + role + " " + width + "x" + height + " in "
                + (System.nanoTime() - start) / 1_000_000 + " ms");
    }

    private void startPlayer() {
        if (player == null) player = new UnityPlayerForActivityOrService(this, this);
    }

    private View puckView() {
        View view = player.getFrameLayout();
        // Unity's view outlives a window, which the host makes again with the puck's screen: a new root for each
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        FrameLayout root = new FrameLayout(this);
        root.addView(view);
        return root;
    }

    /** A view whose surface Unity draws its display of the role into. */
    private View displayView(int role) {
        SurfaceView view = new SurfaceView(this);
        surfaces[role] = view;
        view.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                // surfaceChanged always follows
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                if (view != surfaces[role]) return;
                boolean taken = player.displayChanged(role, holder.getSurface());
                tell(SHOWN + role, taken ? 1f : 0f);
                Log.i(TAG, "role " + role + " surface " + width + "x" + height + " taken=" + taken);
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                if (view != surfaces[role]) return;
                tell(SHOWN + role, 0f);
                player.displayChanged(role, null);
            }
        });
        return view;
    }

    private void touch(Bundle data) {
        MotionEvent event = data.getParcelable("event", MotionEvent.class);
        if (event == null) return;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                tell(HOVER, event.getX(), event.getY());
                break;
            case MotionEvent.ACTION_HOVER_EXIT:
                tell(HOVER, NONE, NONE);
                break;
            default:
                if (player != null && windows[ROLE_PUCK] != null) player.injectEvent(event);
        }
        event.recycle();
    }

    private void detach(int role) {
        if (role < ROLE_PUCK || role > ROLE_COVER || windows[role] == null) return;
        if (role == ROLE_PUCK) {
            player.windowFocusChanged(false);
            player.onPause();
            player.onStop();
            puckHost = null;
            tell(HOVER, NONE, NONE);
        }
        windows[role].release();
        windows[role] = null;
    }
}
