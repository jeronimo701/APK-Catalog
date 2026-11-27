package ru.apkcatalog;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Catalog {
    static final String DEFAULT_URL = "https://proke.ru/tv-api/apps-list?client=dr_adler";
    static boolean webUrl(String value) {
        try { URI u = new URI(value); return ("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme())) && u.getHost() != null && u.getUserInfo() == null; }
        catch (Exception e) { return false; }
    }
    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) != -1) { if (out.size() + n > 8 * 1024 * 1024) throw new IOException("Каталог слишком большой"); out.write(b, 0, n); }
        return out.toString(StandardCharsets.UTF_8.name());
    }
    static List<JSONObject> parse(String text) throws JSONException {
        JSONArray array = new JSONArray(text); List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject app = array.getJSONObject(i);
            if (webUrl(app.optString("url"))) result.add(app);
        }
        return result;
    }
    static String fetch(String address) throws Exception {
        if (!webUrl(address)) throw new IOException("Нужна HTTP или HTTPS ссылка");
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) { String text = read(in); parse(text); return text; }
        } finally { c.disconnect(); }
    }
    static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
}
