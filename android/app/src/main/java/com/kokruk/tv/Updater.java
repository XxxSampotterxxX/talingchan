package com.kokruk.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.view.Gravity;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * อัพเดตแอป TV ในแอป ไม่ต้องลบแล้วลงใหม่:
 * อ่าน ota.json จาก release "tv" ถ้า apk ใหม่กว่า versionCode ที่ติดตั้งอยู่ -> ถาม -> ดาวน์โหลด -> เปิดตัวติดตั้งให้ติดตั้งทับ (ข้อมูลไม่หาย)
 */
class Updater {
    private static final String OTA = "https://github.com/XxxSampotterxxX/talingchan/releases/download/tv/ota.json";
    private static final long EVERY = 15 * 60 * 1000L;

    private final Activity a;
    private long lastCheck = 0;
    private boolean busy = false;
    private String pendingUrl = null, pendingName = null;

    Updater(Activity a) { this.a = a; }

    /** เรียกตอนเปิดแอป และทุกครั้งที่กลับเข้าแอป (เช็กซ้ำไม่เกินทุก 15 นาที) */
    void onResume() {
        if (pendingUrl != null && canInstall()) {
            String u = pendingUrl, n = pendingName;
            pendingUrl = null;
            download(u, n);
            return;
        }
        long now = System.currentTimeMillis();
        if (busy || now - lastCheck < EVERY) return;
        lastCheck = now;
        check();
    }

    @SuppressWarnings("deprecation")
    private int appVer() {
        try { PackageInfo p = a.getPackageManager().getPackageInfo(a.getPackageName(), 0); return p.versionCode; } catch (Exception e) { return 0; }
    }

    private void check() {
        new Thread(() -> {
            try {
                JSONObject j = new JSONObject(httpText(OTA));
                final int apk = j.optInt("apk", 0);
                final String name = j.optString("apkName", ""), notes = j.optString("notes", ""), url = j.optString("apkUrl", "");
                final long size = j.optLong("apkSize", 0);
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || busy || apk <= appVer() || url.isEmpty()) return;
                    ask(name, notes, url, size);
                });
            } catch (Exception e) { /* ไม่มีเน็ต หรือยังไม่มีอัพเดต */ }
        }).start();
    }

    private static String mb(long b) { return b > 0 ? String.format(java.util.Locale.US, " (ประมาณ %.1f MB)", b / 1048576.0) : ""; }

    private void ask(String name, String notes, String url, long size) {
        busy = true;
        new AlertDialog.Builder(a)
                .setTitle("มีแอปเวอร์ชันใหม่ " + name)
                .setMessage((notes.isEmpty() ? "" : notes + "\n\n") + "อัพเดตในแอปได้เลย กด \"ติดตั้ง\" ทับของเดิม ข้อมูลไม่หาย" + mb(size))
                .setPositiveButton("อัพเดตเลย", (d, w) -> start(url, name))
                .setNegativeButton("ภายหลัง", null)
                .setOnDismissListener(d -> busy = false)
                .show();
    }

    private boolean canInstall() {
        if (Build.VERSION.SDK_INT < 26) return true;
        return a.getPackageManager().canRequestPackageInstalls();
    }

    private void start(String url, String name) {
        if (canInstall()) { download(url, name); return; }
        pendingUrl = url;
        pendingName = name;
        new AlertDialog.Builder(a)
                .setTitle("ขออนุญาตติดตั้งอัพเดต")
                .setMessage("เปิด \"อนุญาตจากแหล่งที่มานี้\" ให้ Battle of Kokruk แล้วกด Back กลับมาที่เกม การอัพเดตจะเริ่มต่อเอง (ทำครั้งเดียว)\n\nถ้าหน้าตั้งค่าไม่เปิด: ตั้งค่า > แอป > สิทธิ์พิเศษ > ติดตั้งแอปที่ไม่รู้จัก")
                .setPositiveButton("ไปที่ตั้งค่า", (d, w) -> {
                    try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); }
                    catch (Exception e) {
                        try { a.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
                        catch (Exception e2) { Toast.makeText(a, "เปิดหน้าตั้งค่าไม่ได้", Toast.LENGTH_LONG).show(); }
                    }
                })
                .setNegativeButton("ยกเลิก", (d, w) -> pendingUrl = null)
                .show();
    }

    private void download(String url, String name) {
        busy = true;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * a.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad / 2);
        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        final TextView txt = new TextView(a);
        txt.setGravity(Gravity.END);
        box.addView(bar);
        box.addView(txt);
        final AlertDialog dlg = new AlertDialog.Builder(a).setTitle("กำลังดาวน์โหลดแอป " + name).setView(box).setCancelable(false).show();
        new Thread(() -> {
            File dir = new File(a.getCacheDir(), "apk");
            dir.mkdirs();
            File f = new File(dir, "BOK-TV.apk");
            try {
                HttpURLConnection c = open(url);
                if (c.getResponseCode() != 200) throw new IOException("http " + c.getResponseCode());
                long total = c.getContentLength(), done = 0, last = 0;
                try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        o.write(buf, 0, n);
                        done += n;
                        if (done - last > 131072 || done == total) {
                            last = done;
                            final long d0 = done;
                            a.runOnUiThread(() -> {
                                if (total > 0) { bar.setIndeterminate(false); bar.setProgress((int) (d0 * 1000 / total)); }
                                else bar.setIndeterminate(true);
                                txt.setText(String.format(java.util.Locale.US, "%.1f / %.1f MB", d0 / 1048576.0, Math.max(total, d0) / 1048576.0));
                            });
                        }
                    }
                } finally { c.disconnect(); }
                if (total > 0 && done != total) throw new IOException("short");
                a.runOnUiThread(() -> {
                    dlg.dismiss();
                    busy = false;
                    Uri u = FileProvider.getUriForFile(a, a.getPackageName() + ".files", f);
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(u, "application/vnd.android.package-archive");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { a.startActivity(i); }
                    catch (Exception e) { Toast.makeText(a, "เปิดตัวติดตั้งไม่ได้", Toast.LENGTH_LONG).show(); }
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> {
                    dlg.dismiss();
                    busy = false;
                    Toast.makeText(a, "ดาวน์โหลดไม่สำเร็จ ลองใหม่ภายหลัง", Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "BOK-TV");
        c.setRequestProperty("Cache-Control", "no-cache");
        return c;
    }

    private static String httpText(String url) throws IOException {
        HttpURLConnection c = open(url + "?t=" + System.currentTimeMillis());
        try {
            if (c.getResponseCode() != 200) throw new IOException("http " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                return o.toString("UTF-8");
            }
        } finally { c.disconnect(); }
    }
}
