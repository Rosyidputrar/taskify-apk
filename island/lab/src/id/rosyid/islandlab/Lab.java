package id.rosyid.islandlab;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Isi sesi contoh dan tujuh cara menampilkannya. */
final class Lab {
    static final String CHANNEL = "lab";
    static final long FOCUS_MS = 3 * 60_000L, REST_MS = 60_000L;
    private static final String PIC = "miui.focus.pic_fire", ACT = "miui.focus.action_";
    private static final int[] FIRE = {R.drawable.fire_1, R.drawable.fire_2, R.drawable.fire_3, R.drawable.fire_4};

    /** Sesi yang sedang tampil. */
    static final class Session {
        boolean rest, paused;
        long total = FOCUS_MS, endsAt = SystemClock.elapsedRealtime() + FOCUS_MS, left = FOCUS_MS;
        int frame;

        long remaining() { return paused ? left : Math.max(0, endsAt - SystemClock.elapsedRealtime()); }
        void pause() { if (!paused) { left = remaining(); paused = true; } }
        void resume() { if (paused) { endsAt = SystemClock.elapsedRealtime() + left; paused = false; } }
        void next() { rest = !rest; paused = false; total = rest ? REST_MS : FOCUS_MS; endsAt = SystemClock.elapsedRealtime() + total; }
    }

    static final String[] TITLES = {
        "Notifikasi biasa", "Pola Xiaomi berwarna", "Island kecil: api, cara A", "Island kecil: api, cara B",
        "Island dibuka: desain sendiri, diam", "Island dibuka: desain sendiri, bergerak", "Gabungan pola Xiaomi dan desain sendiri",
    };
    static final String[] LOOK = {
        "Tarik panel notifikasi, lalu buka notifikasinya. Lilin tampil dan apinya bergerak?",
        "Island tampil? Tekan lama atau ketuk untuk membukanya. Latar gelap dan tombol oranye terlihat?",
        "Lihat pil kecil di atas layar. Ada gambar api, dan bergerak?",
        "Sama seperti tes 3, tetapi apinya digerakkan aplikasi. Bergerak, atau malah berkedip?",
        "Buka island-nya. Tampil lilin seperti pratinjau di atas?",
        "Sama seperti tes 5. Apinya bergerak, dan Jeda membuatnya padam?",
        "Tampil lilin, tampilan Xiaomi, atau tidak keduanya?",
    };

    private Lab() {}

    static void channel(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, "Uji island", NotificationManager.IMPORTANCE_LOW));
    }

    static Notification build(Context c, int test, Session s) {
        channel(c);
        String title = s.rest ? "Regangkan badan" : "Tulis laporan";
        String sub = s.paused ? "Dijeda" : "Tes " + test;
        // Builder polos dan kategori alarm: resep yang sudah terbukti membuat island tampil.
        Notification.Builder b = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_small).setContentTitle(title).setContentText(sub)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_ALARM)
            .setContentIntent(PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        if (!s.paused) b.setWhen(System.currentTimeMillis() + s.remaining()).setUsesChronometer(true).setChronometerCountDown(true).setShowWhen(true);
        if (test == 1) {
            // Tanpa tombol sistem, Android 12+ menunda notifikasi layanan sekitar 10 detik.
            if (android.os.Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
            RemoteViews small = new RemoteViews(c.getPackageName(), R.layout.row_small);
            small.setTextViewText(R.id.title, title);
            small.setTextViewText(R.id.sub, sub);
            clock(small, s);
            return b.setStyle(new Notification.DecoratedCustomViewStyle()).setCustomContentView(small).setCustomBigContentView(card(c, s, title, sub, true)).build();
        }
        Notification.Action first = action(c, s.paused ? R.drawable.ic_play_light : R.drawable.ic_pause_light, s.paused ? "Lanjut" : "Jeda", s.paused ? "action_restart_timer" : "action_pause_timer", LabService.TOGGLE);
        Notification.Action second = action(c, R.drawable.ic_close_light, "Berhenti", "action_close", LabService.STOP);
        Notification n = b.addAction(first).addAction(second).build();
        try {
            if (test != 5 && test != 6) n.extras.putString("miui.focus.param", new JSONObject().put("protocol", 1).put("scene", "timer").put("ticker", "Fokus").put("content", sub)
                .put("enableFloat", false).put("updatable", true).put("param_v2", param(s, test, title)).toString());
            if (test >= 5) {
                if (test != 7) n.extras.putString("miui.focus.param.custom", param(s, test, title).toString());
                for (String key : new String[] {"miui.focus.rv", "miui.focus.rvNight", "miui.focus.rv.island.expand"}) n.extras.putParcelable(key, card(c, s, title, sub, test != 5));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        Bundle pics = new Bundle(), acts = new Bundle();
        pics.putParcelable(PIC, Icon.createWithResource(c, s.paused ? R.drawable.ic_pause_light : test == 3 ? R.drawable.fire_anim : R.drawable.fire_1));
        for (int i = 0; i < FIRE.length; i++) pics.putParcelable(PIC + i, Icon.createWithResource(c, FIRE[i]));
        acts.putParcelable(ACT + 1, first);
        acts.putParcelable(ACT + 2, second);
        n.extras.putBundle("miui.focus.pics", pics);
        n.extras.putBundle("miui.focus.actions", acts);
        n.extras.putBoolean("miui.showAction", true);
        return n;
    }

    private static Notification.Action action(Context c, int icon, String title, String name, String command) {
        Bundle extra = new Bundle();
        extra.putString("icon_name", name);
        return new Notification.Action.Builder(Icon.createWithResource(c, icon), title, LabService.intent(c, command)).addExtras(extra).build();
    }

    private static JSONObject timer(Session s) throws JSONException {
        long now = System.currentTimeMillis();
        return new JSONObject().put("timerType", s.paused ? -2 : -1).put("timerWhen", now + s.remaining() + 900).put("timerSystemCurrent", now).put("timerTotal", s.total);
    }

    static JSONObject param(Session s, int test, String title) throws JSONException {
        String accent = s.rest ? "#8FD4A4" : "#FF9A7A";
        JSONObject picture = new JSONObject();
        if (test == 2) picture.put("type", 2).put("pic", "hourglass").put("autoplay", !s.paused);
        else picture.put("type", 1).put("pic", test == 4 && !s.paused ? PIC + s.frame % FIRE.length : PIC).put("autoplay", !s.paused).put("loop", true);
        JSONObject island = new JSONObject().put("islandProperty", 1).put("islandOrder", true).put("expandedTime", 60).put("islandTimeout", 43200).put("highlightColor", accent)
            .put("bigIslandArea", new JSONObject().put("imageTextInfoLeft", new JSONObject().put("type", 1).put("picInfo", picture)).put("sameWidthDigitInfo", new JSONObject().put("timerInfo", timer(s))))
            .put("smallIslandArea", new JSONObject().put("picInfo", picture));
        JSONObject p = new JSONObject().put("protocol", 1).put("updatable", true).put("enableFloat", false).put("ticker", "Fokus").put("aodTitle", "Mode Fokus").put("aodPic", PIC)
            .put("business", "countdown").put("islandFirstFloat", true).put("param_island", island);
        if (test == 5 || test == 6) return p;
        JSONObject one = new JSONObject().put("action", ACT + 1), two = new JSONObject().put("action", ACT + 2);
        if (test == 2) {
            p.put("bgInfo", new JSONObject().put("type", 1).put("colorBg", "#1A1F24"));
            one.put("type", 2).put("actionTitle", s.paused ? "Lanjut" : "Jeda").put("actionTitleColor", "#141414").put("actionTitleColorDark", "#141414").put("actionBgColor", accent).put("actionBgColorDark", accent);
            two.put("type", 2).put("actionTitle", "Berhenti").put("actionTitleColor", "#ECE5D8").put("actionTitleColorDark", "#ECE5D8").put("actionBgColor", "#272E35").put("actionBgColorDark", "#272E35");
        }
        return p.put("highlightInfo", new JSONObject().put("timerInfo", timer(s)).put("subContent", title).put("colorSubContent", accent).put("colorSubContentDark", accent).put("picFunction", PIC))
            .put("actions", new JSONArray().put(one).put(two))
            .put("animTextInfo", new JSONObject().put("timerInfo", timer(s)).put("content", title).put("colorContent", "#99000000").put("colorContentDark", "#80FFFFFF")
                .put("animIconInfo", test == 2 ? new JSONObject().put("type", 2).put("src", "hourglass_big").put("autoplay", !s.paused) : new JSONObject().put("type", 1).put("src", PIC).put("autoplay", !s.paused).put("loop", true)));
    }

    /** Kartu sesuai Figma. [moving] false = tanpa ViewFlipper, untuk membedakan "ditolak" dari "tidak bergerak". */
    static RemoteViews card(Context c, Session s, String title, String sub, boolean moving) {
        RemoteViews v = new RemoteViews(c.getPackageName(), moving ? R.layout.card_anim : R.layout.card_still);
        float d = c.getResources().getDisplayMetrics().density;
        float part = s.total <= 0 ? 0 : Math.min(1f, s.remaining() / (float) s.total);
        float top = 156 - 8 - (16 + 58 * part);
        v.setTextViewText(R.id.title, title);
        v.setTextViewText(R.id.sub, sub);
        v.setTextViewText(R.id.tab, s.rest ? "ISTIRAHAT" : "FOKUS");
        v.setInt(R.id.tab, "setBackgroundResource", s.rest ? R.drawable.tab_rest : R.drawable.tab_focus);
        clock(v, s);
        show(v, R.id.candle, !s.rest);
        show(v, R.id.cup, s.rest);
        show(v, R.id.flame_box, !s.rest && !s.paused);
        show(v, R.id.smoke_box, !s.rest && s.paused);
        show(v, R.id.steam_box, s.rest && !s.paused);
        if (!s.rest) v.setImageViewBitmap(R.id.candle, candle(part, !s.paused));
        v.setViewPadding(R.id.flame_box, 0, Math.round((top - 45) * d), 0, 0);
        v.setViewPadding(R.id.smoke_box, 0, Math.round((top - 56) * d), 0, 0);
        v.setViewPadding(R.id.steam_box, 0, Math.round(44 * d), 0, 0);
        button(v, R.id.btn1, R.id.btn1_icon, R.id.btn1_text, s.rest ? R.drawable.bg_rest : R.drawable.bg_accent, s.paused ? R.drawable.ic_play_dark : R.drawable.ic_pause_dark, s.paused ? "Lanjut" : "Jeda", "#141414", LabService.intent(c, LabService.TOGGLE));
        button(v, R.id.btn2, R.id.btn2_icon, R.id.btn2_text, R.drawable.bg_quiet, s.paused ? R.drawable.ic_close_light : R.drawable.ic_next_light, s.paused ? "Berhenti" : "Lewati", "#ECE5D8", LabService.intent(c, s.paused ? LabService.STOP : LabService.NEXT));
        return v;
    }

    private static void show(RemoteViews v, int id, boolean on) { v.setViewVisibility(id, on ? View.VISIBLE : View.GONE); }

    private static void clock(RemoteViews v, Session s) {
        v.setChronometerCountDown(R.id.clock, true);
        v.setChronometer(R.id.clock, SystemClock.elapsedRealtime() + s.remaining(), null, !s.paused);
    }

    private static void button(RemoteViews v, int id, int iconId, int textId, int bg, int icon, String text, String color, PendingIntent tap) {
        v.setInt(id, "setBackgroundResource", bg);
        v.setImageViewResource(iconId, icon);
        v.setTextViewText(textId, text);
        v.setTextColor(textId, Color.parseColor(color));
        v.setOnClickPendingIntent(id, tap);
    }

    /** Lilin tanpa api, tinggi mengikuti sisa waktu. Bidang 108 x 172, digambar 2x. */
    static Bitmap candle(float part, boolean lit) {
        float k = 2f, base = 156, h = 16 + 58 * part, top = base - 8 - h;
        Bitmap out = Bitmap.createBitmap((int) (108 * k), (int) (172 * k), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.scale(k, k);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (lit) {
            p.setShader(new RadialGradient(54, top - 18, 62, new int[] {0x73F59A4A, 0x33F59A4A, 0x00F59A4A}, new float[] {0, .5f, 1}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, 108, 172, p);
            p.setShader(null);
        }
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(0xFFFF9A7A);
        c.drawCircle(92, base - 5, 8, p);
        p.setStyle(Paint.Style.FILL);
        rect(c, p, 35, top, 38, h, 0xFFEADFC6, 6);
        rect(c, p, 61, top + 4, 12, h - 4, 0xFFC9BA97, 4);
        rect(c, p, 38, top + 4, 8, Math.min(24, h - 6), 0xCCFFF6E0, 4);
        rect(c, p, 52.5f, top - 8, 3, 10, 0xFFB9B1A3, 1.5f);
        rect(c, p, 18, base - 10, 72, 12, 0xFFFF9A7A, 6);
        return out;
    }

    private static void rect(Canvas c, Paint p, float x, float y, float w, float h, int color, float r) {
        p.setColor(color);
        c.drawRoundRect(new RectF(x, y, x + w, y + h), r, r, p);
    }
}
