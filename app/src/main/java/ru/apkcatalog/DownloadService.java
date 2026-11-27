package ru.apkcatalog;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.Locale;

public class DownloadService extends Service {
    static final String ACTION = "ru.apkcatalog.PROGRESS";
    static volatile boolean running;
    private volatile boolean cancelled;
    private volatile HttpURLConnection connection;
    private Thread worker;
    private volatile boolean finished;
    private PowerManager.WakeLock wakeLock;
    private long lastUpdate;
    private static final int ID = 7;
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onCreate() {
        super.onCreate(); running = true;
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("downloads", "Загрузка APK", NotificationManager.IMPORTANCE_LOW));
        startForeground(ID, notification("Подготовка…"));
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ApkCatalog:downloads");
        wakeLock.acquire(2 * 60 * 60 * 1000L);
    }
    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, DownloadService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, "downloads").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("APK Каталог").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null, "Остановить", stop).build()).build();
    }
    private void progress(String text, boolean force) {
        long now = SystemClock.elapsedRealtime(); if (!force && now - lastUpdate < 700) return; lastUpdate = now;
        Catalog.prefs(this).edit().putString("progress", text).apply();
        if (!cancelled) getSystemService(NotificationManager.class).notify(ID, notification(text));
        sendBroadcast(new Intent(ACTION).setPackage(getPackageName()));
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || "stop".equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (worker != null) return START_NOT_STICKY;
        String tree = intent.getStringExtra("folder");
        worker = new Thread(() -> process(tree), "apk-downloads"); worker.start(); return START_NOT_STICKY;
    }
    private void checkCancelled() throws IOException { if (cancelled || Thread.currentThread().isInterrupted()) throw new IOException("Остановлено"); }
    private void process(String tree) {
        int success = 0, failed = 0; StringBuilder errors = new StringBuilder();
        try {
            JSONArray queue;
            try (InputStream in = new FileInputStream(new File(getFilesDir(), "queue.json"))) { queue = new JSONArray(Catalog.read(in)); }
            if (tree == null) throw new IOException("Папка не выбрана");
            Uri root = Uri.parse(tree);
            for (int i = 0; i < queue.length(); i++) {
                checkCancelled(); JSONObject app = queue.getJSONObject(i);
                String name = app.optString("name", "Приложение");
                try { download(app, root, (i + 1) + "/" + queue.length() + " · " + name); success++; }
                catch (Exception e) { if (cancelled) break; failed++; errors.append("\n").append(name).append(": ").append(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()); }
            }
            progress((cancelled ? "Остановлено. " : "Готово. ") + "Сохранено: " + success + ", ошибок: " + failed + errors, true);
        } catch (Exception e) { progress(cancelled ? "Скачивание остановлено" : "Ошибка: " + e.getMessage(), true); }
        finally {
            finished = true;
            running = false; sendBroadcast(new Intent(ACTION).setPackage(getPackageName()));
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
        }
    }
    private void download(JSONObject app, Uri root, String label) throws Exception {
        String address = app.getString("url"); if (!Catalog.webUrl(address)) throw new IOException("Неверная ссылка");
        File temp = File.createTempFile("apk-", ".part", getCacheDir()); Uri document = null; boolean saved = false;
        try {
            progress(label + " · Подключение…", true);
            HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection(); connection = c;
            c.setConnectTimeout(12000); c.setReadTimeout(20000); c.setInstanceFollowRedirects(true);
            long done = 0;
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try {
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                long total = c.getContentLengthLong();
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[65536]; int n;
                    while ((n = in.read(buffer)) != -1) {
                        checkCancelled(); out.write(buffer, 0, n); hash.update(buffer, 0, n); done += n;
                        progress(label + " · " + (total > 0 ? done * 100 / total + "%" : String.format(Locale.ROOT, "%.1f МБ", done / 1048576.0)), false);
                    }
                }
                if (total > 0 && done != total) throw new IOException("Файл скачан не полностью");
            } finally { c.disconnect(); connection = null; }
            checkCancelled();
            long expectedSize = app.optLong("fileSize", 0);
            if (expectedSize > 0 && done != expectedSize) throw new IOException("Размер отличается от каталога. Обновите список.");
            String expectedHash = app.optString("sha256", "");
            StringBuilder actual = new StringBuilder(); for (byte b : hash.digest()) actual.append(String.format(Locale.ROOT, "%02x", b & 255));
            if (!expectedHash.isEmpty() && !expectedHash.equalsIgnoreCase(actual.toString())) throw new IOException("SHA-256 отличается от каталога. Обновите список.");
            // Reject HTML/error pages even when the catalog does not supply a hash.
            try (InputStream header = new FileInputStream(temp)) {
                if (header.read() != 'P' || header.read() != 'K' || header.read() != 3 || header.read() != 4) throw new IOException("Сервер вернул не APK");
            }
            progress(label + " · Сохранение в папку…", true);
            String name = app.optString("id", app.optString("name", "app")) + "-" + app.optString("versionName", "download");
            name = name.replaceAll("[^\\p{L}\\p{N}._-]", "_"); if (name.length() > 140) name = name.substring(0, 140);
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root));
            document = DocumentsContract.createDocument(getContentResolver(), parent, "application/vnd.android.package-archive", name + ".apk");
            if (document == null) throw new IOException("Не удалось создать файл. Выберите другую папку.");
            try (InputStream in = new FileInputStream(temp); OutputStream out = getContentResolver().openOutputStream(document, "w")) {
                if (out == null) throw new IOException("Нет доступа к папке");
                byte[] buffer = new byte[65536]; int n;
                while ((n = in.read(buffer)) != -1) { checkCancelled(); out.write(buffer, 0, n); }
                out.flush();
            }
            saved = true;
        } finally {
            temp.delete();
            if (!saved && document != null) try { DocumentsContract.deleteDocument(getContentResolver(), document); } catch (Exception ignored) {}
        }
    }
    @Override public void onTimeout(int startId, int fgsType) { stopSelf(); }
    @Override public void onDestroy() {
        cancelled = true; if (worker != null) worker.interrupt();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        HttpURLConnection c = connection; if (c != null) new Thread(c::disconnect).start();
        // The worker owns running until it finishes cleaning up a partially written document.
        if (worker == null) running = false;
        if (!finished) Catalog.prefs(this).edit().putString("progress", "Скачивание остановлено").apply();
        sendBroadcast(new Intent(ACTION).setPackage(getPackageName())); super.onDestroy();
    }
}
