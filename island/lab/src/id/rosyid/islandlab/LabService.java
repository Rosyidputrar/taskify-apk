package id.rosyid.islandlab;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Menjalankan satu tes. Island hanya tampil bila notifikasinya milik foreground service. */
public final class LabService extends Service {
    static final String START = "start", TOGGLE = "toggle", NEXT = "next", STOP = "stop", TEST = "test";
    static int running;
    private static final int ID = 7;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Lab.Session session;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (session == null) return;
            if (!session.paused && session.remaining() == 0) session.next();
            session.frame++;
            if (!session.paused) getSystemService(NotificationManager.class).notify(ID, note());
            // Tes 4 mengganti gambar api sendiri; tes lain cukup memendekkan lilin.
            handler.postDelayed(this, running == 4 ? 600 : 10_000);
        }
    };

    static PendingIntent intent(Context c, String command) {
        return PendingIntent.getService(c, command.hashCode(), new Intent(c, LabService.class).setAction(command), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification note() { return Lab.build(this, running, session); }

    private void foreground() {
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(ID, note());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String command = intent == null ? STOP : String.valueOf(intent.getAction());
        handler.removeCallbacks(tick);
        if (command.equals(START)) {
            // Tes sebelumnya dibersihkan dulu supaya hasilnya tidak tercampur.
            if (session != null) stopForeground(STOP_FOREGROUND_REMOVE);
            running = intent.getIntExtra(TEST, 1);
            session = new Lab.Session();
        }
        if (session == null || command.equals(STOP)) {
            if (session == null) { running = 1; session = new Lab.Session(); foreground(); }
            session = null;
            running = 0;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (command.equals(TOGGLE)) { if (session.paused) session.resume(); else session.pause(); }
        if (command.equals(NEXT)) session.next();
        foreground();
        handler.postDelayed(tick, running == 4 ? 600 : 10_000);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { handler.removeCallbacks(tick); running = 0; super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
