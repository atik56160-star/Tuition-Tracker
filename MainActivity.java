package com.tuition.tracker;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.View;
import android.view.Window;
import android.webkit.*;
import android.widget.Toast;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private static final int PICK = 7;
    static final String NOTIF = "android.permission.POST_NOTIFICATIONS";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setBars(false);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0f1528"));
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith("file:")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { Toast.makeText(MainActivity.this, "No app can open this.", Toast.LENGTH_SHORT).show(); }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(i, PICK); } catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK && fileCb != null) {
            Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
            fileCb.onReceiveValue(u == null ? null : new Uri[]{u});
            fileCb = null;
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.appBack?appBack():false", r -> { if (!"true".equals(r)) finish(); });
    }

    void setBars(boolean light) {
        Window w = getWindow();
        int c = Color.parseColor(light ? "#f5f6fa" : "#0f1528");
        w.setStatusBarColor(c);
        w.setNavigationBarColor(c);
        int f = 0;
        if (light) {
            f = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(f);
    }

    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, Alarm.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        try {
            JSONObject j = new JSONObject(c.getSharedPreferences("rem", 0).getString("j", "{}"));
            if (!j.optBoolean("on")) return;
            String[] hm = j.optString("time", "17:00").split(":");
            Calendar t = Calendar.getInstance();
            t.set(Calendar.HOUR_OF_DAY, Integer.parseInt(hm[0]));
            t.set(Calendar.MINUTE, Integer.parseInt(hm[1]));
            t.set(Calendar.SECOND, 0);
            if (t.getTimeInMillis() <= System.currentTimeMillis() + 1000) t.add(Calendar.DAY_OF_MONTH, 1);
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.getTimeInMillis(), pi);
        } catch (Exception e) { }
    }

    public static class Alarm extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent in) {
            if (!Intent.ACTION_BOOT_COMPLETED.equals(in.getAction())) notifyDue(c);
            schedule(c);
        }
    }

    static void notifyDue(Context c) {
        try {
            JSONObject j = new JSONObject(c.getSharedPreferences("rem", 0).getString("j", "{}"));
            if (!j.optBoolean("on")) return;
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            int wd = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1;
            JSONArray l = j.optJSONArray("list");
            List<String> due = new ArrayList<>();
            for (int i = 0; l != null && i < l.length(); i++) {
                JSONObject s = l.getJSONObject(i);
                JSONArray d = s.optJSONArray("d");
                boolean on = false;
                for (int k = 0; d != null && k < d.length(); k++) if (d.optInt(k) == wd) on = true;
                if (on && !today.equals(s.optString("l"))) due.add(s.optString("n"));
            }
            if (due.isEmpty()) return;
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(NOTIF) != PackageManager.PERMISSION_GRANTED) return;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel("class", "Class reminders", NotificationManager.IMPORTANCE_DEFAULT));
                b = new Notification.Builder(c, "class");
            } else b = new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.ic_popup_reminder)
             .setContentTitle(due.size() == 1 ? "Class due today" : due.size() + " classes due today")
             .setContentText(String.join(", ", due))
             .setAutoCancel(true)
             .setContentIntent(PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
            nm.notify(1, b.build());
        } catch (Exception e) { }
    }

    class Bridge {
        @JavascriptInterface
        public boolean save(String name, String data) {
            try {
                byte[] bytes = data.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    cv.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                    Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    try (OutputStream os = getContentResolver().openOutputStream(u)) { os.write(bytes); }
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    try (FileOutputStream os = new FileOutputStream(new File(dir, name))) { os.write(bytes); }
                }
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface
        public void setReminders(String json) {
            getSharedPreferences("rem", 0).edit().putString("j", json).apply();
            schedule(MainActivity.this);
        }
        @JavascriptInterface
        public void askNotify() {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(NOTIF) != PackageManager.PERMISSION_GRANTED)
                runOnUiThread(() -> requestPermissions(new String[]{NOTIF}, 1));
        }
        @JavascriptInterface
        public void setTheme(boolean light) { runOnUiThread(() -> setBars(light)); }
    }
}
