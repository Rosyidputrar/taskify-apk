package id.rosyid.islandlab;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Pratinjau rancangan, tujuh tes, dan catatan hasil yang bisa disalin. */
public final class MainActivity extends Activity {
    private static final String[] ANSWERS = {"Sesuai", "Sebagian", "Tidak"};
    private LinearLayout page;
    private SharedPreferences notes;
    private String focus = "memeriksa…";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        notes = getSharedPreferences("hasil", MODE_PRIVATE);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(20), dp(20), dp(40));
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);
        command(getIntent());
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
    }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); command(intent); }

    /** Dipakai uji emulator: layar yang terus bergerak tidak bisa dibaca uiautomator. */
    private void command(Intent intent) {
        String action = intent.getStringExtra("perintah");
        if (action != null) startForegroundService(new Intent(this, LabService.class).setAction(action).putExtra(LabService.TEST, intent.getIntExtra(LabService.TEST, 1)));
    }

    @Override protected void onResume() {
        super.onResume();
        draw();
        // SystemUI bisa lambat menjawab.
        new Thread(() -> { String answer = allowed(); runOnUiThread(() -> { if (!answer.equals(focus)) { focus = answer; draw(); } }); }).start();
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) { draw(); }

    private void draw() {
        page.removeAllViews();
        text("Island Lab", 30, R.color.ink, R.font.fraunces_semibold, 0);
        text("Uji tampilan notifikasi Taskify di HP ini. Terpisah dari Taskify dan tidak memakai data apa pun.", 15, R.color.soft, R.font.instrument_sans_regular, 4);
        text("Harus terlihat seperti ini", 18, R.color.ink, R.font.fraunces_semibold, 24);
        Lab.Session run = new Lab.Session(), paused = new Lab.Session(), rest = new Lab.Session();
        paused.left = 100_000; paused.paused = true; rest.next();
        preview(run, "Tulis laporan", "Berjalan");
        preview(paused, "Tulis laporan", "Dijeda");
        preview(rest, "Regangkan badan", "Istirahat");

        text("Sebelum mulai", 18, R.color.ink, R.font.fraunces_semibold, 28);
        boolean on = getSystemService(NotificationManager.class).areNotificationsEnabled();
        text("Notifikasi: " + (on ? "diizinkan" : "BELUM diizinkan") + "\nNotifikasi fokus: " + focus + "\nProtokol island: " + protocol(), 15, R.color.soft, R.font.instrument_sans_regular, 4);
        text("Buka setelan notifikasi, lalu izinkan Notifikasi fokus dan Notifikasi mengambang untuk Island Lab.", 15, R.color.soft, R.font.instrument_sans_regular, 6);
        button(page, "Buka setelan notifikasi", false, v -> startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));

        text("Tes", 18, R.color.ink, R.font.fraunces_semibold, 28);
        text("Tekan Jalankan, kembali ke layar utama, lalu catat yang kamu lihat.", 15, R.color.soft, R.font.instrument_sans_regular, 4);
        for (int i = 1; i <= Lab.TITLES.length; i++) test(i);

        button(page, "Hentikan tes", false, v -> { startService(new Intent(this, LabService.class).setAction(LabService.STOP)); page.postDelayed(this::draw, 300); });
        button(page, "Salin hasil", true, v -> {
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Hasil Island Lab", report()));
            Toast.makeText(this, "Hasil disalin. Tempelkan ke chat.", Toast.LENGTH_LONG).show();
        });
    }

    private void test(int n) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setBackground(round(getColor(R.color.card), 20));
        page.addView(box, params(12));
        LinearLayout keep = page;
        page = box;
        text(n + ". " + Lab.TITLES[n - 1], 16, R.color.ink, R.font.instrument_sans_semibold, 0);
        text(Lab.LOOK[n - 1], 14, R.color.soft, R.font.instrument_sans_regular, 4);
        button(box, LabService.running == n ? "Sedang berjalan · ulangi" : "Jalankan tes " + n, true, v -> {
            startForegroundService(new Intent(this, LabService.class).setAction(LabService.START).putExtra(LabService.TEST, n));
            page.postDelayed(this::draw, 400);
        });
        LinearLayout row = new LinearLayout(this);
        box.addView(row, params(8));
        String saved = notes.getString("t" + n, "");
        for (String a : ANSWERS) {
            Button b = plain(a, a.equals(saved));
            b.setContentDescription("Tes " + n + ": " + a + (a.equals(saved) ? ", dipilih" : ""));
            b.setOnClickListener(v -> { notes.edit().putString("t" + n, a).apply(); draw(); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
            if (row.getChildCount() > 0) p.leftMargin = dp(8);
            row.addView(b, p);
        }
        page = keep;
    }

    private void preview(Lab.Session s, String title, String sub) {
        FrameLayout holder = new FrameLayout(this);
        holder.addView(Lab.card(this, s, title, sub, true).apply(this, holder));
        page.addView(holder, params(10));
        for (int id : new int[] {R.id.btn1, R.id.btn2}) { View b = holder.findViewById(id); b.setOnClickListener(null); b.setClickable(false); }
    }

    private String report() {
        StringBuilder out = new StringBuilder("Island Lab · " + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " · " + Build.VERSION.INCREMENTAL
            + "\nNotifikasi fokus: " + focus + " · protokol " + protocol());
        for (int i = 1; i <= Lab.TITLES.length; i++) out.append("\n").append(i).append(". ").append(Lab.TITLES[i - 1]).append(": ").append(notes.getString("t" + i, "belum dicoba"));
        return out.toString();
    }

    private int protocol() { return Settings.System.getInt(getContentResolver(), "notification_focus_protocol", 0); }

    private String allowed() {
        try {
            Bundle ask = new Bundle();
            ask.putString("package_name", getPackageName());
            Bundle answer = getContentResolver().call(Uri.parse("content://miui.statusbar.notification.public"), "canShowFocus", getPackageName(), ask);
            if (answer != null) for (String key : new String[] {"canShowFocus", "result"}) if (answer.containsKey(key)) return answer.getBoolean(key) ? "diizinkan" : "BELUM diizinkan";
        } catch (RuntimeException e) {
            return "tidak didukung HP ini";
        }
        return "tidak diketahui";
    }

    private void text(String s, int sp, int color, int font, int top) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(getColor(color)); t.setTypeface(getResources().getFont(font));
        t.setLineSpacing(0, 1.15f);
        page.addView(t, params(top));
    }

    private void button(LinearLayout to, String label, boolean strong, View.OnClickListener tap) {
        Button b = plain(label, strong);
        b.setOnClickListener(tap);
        LinearLayout.LayoutParams p = params(12);
        p.height = dp(48);
        to.addView(b, p);
    }

    private Button plain(String label, boolean strong) {
        Button b = new Button(this);
        b.setText(label); b.setAllCaps(false); b.setTextSize(15); b.setStateListAnimator(null); b.setGravity(Gravity.CENTER); b.setPadding(dp(8), 0, dp(8), 0);
        b.setTypeface(getResources().getFont(R.font.instrument_sans_semibold));
        b.setTextColor(getColor(strong ? R.color.paper : R.color.ink));
        GradientDrawable bg = round(strong ? getColor(R.color.accent) : 0, 24);
        if (!strong) bg.setStroke(dp(1), ColorStateList.valueOf(getColor(R.color.soft)).withAlpha(110));
        b.setBackground(bg);
        return b;
    }

    private GradientDrawable round(int color, int radius) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius)); return g; }
    private LinearLayout.LayoutParams params(int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); p.topMargin = dp(top); return p; }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
