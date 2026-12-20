package me.echodot.presence;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

public final class Beacon {
    private static final Pattern LABEL=Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} ._+#&()（）!·™®-]{0,47}");
    private static final Pattern BLOCKED=Pattern.compile("(?i)(?:\\s-\\s|www\\.|\\.(?:exe|apk|html?|pdf)$|[\\w-]+\\.(?:com|net|org|cn|io|online|dev)\\b)");
    private static final Pattern PLACEHOLDER=Pattern.compile(
        "(?i)(?:^|\\.)(?:example\\.(?:com|org|net)|example|invalid|test|localhost)$");
    static String label(String value) {
        if (value == null || value.length()>96) return "";
        String text=Normalizer.normalize(value.trim(), Normalizer.Form.NFC);
        return LABEL.matcher(text).matches() && !BLOCKED.matcher(text).find() ? text : "";
    }
    static String normalize(String value) {
        String url = value.trim().replaceFirst("/+$", "");
        if (url.isEmpty()) return "";
        if (!url.contains("://")) url = "https://" + url;
        if (url.length() > 253 || !url.matches("(?i)https://[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")) return "";
        String host=url.substring(8);
        return PLACEHOLDER.matcher(host).find() ? "" : "https://" + host;
    }

    static boolean validKey(String key) {
        return key.matches("[A-Za-z0-9_-]{24}");
    }

    static int post(String base, String key, boolean active) {
        return post(base,key,active,"");
    }

    static int post(String base, String key, boolean active, String app) {
        base=normalize(base);
        if (base.isEmpty() || !validKey(key)) return -1;
        byte[] body=(active ? label(app) : "").getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection)new URL(base + (active ? "/v1/heartbeat" : "/v1/offline")).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod("POST");
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setRequestProperty("User-Agent", "EchoDot/0.2");
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            try (java.io.OutputStream stream=c.getOutputStream()) {
                if (body.length>0) stream.write(body);
            }
            return c.getResponseCode();
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
