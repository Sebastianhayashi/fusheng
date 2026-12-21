package tw.colin.floatlyrics.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * NetEase's "eapi" request signing, used by the app endpoints (e.g. song/lyric/v1, which is the
 * one that returns YRC word timing). The body is AES-128-ECB of "path-36cd479b6b5-json-36cd479b6b5-md5".
 * Same scheme as Lyricify Lyrics Helper's EapiHelper (Apache-2.0) and NeteaseCloudMusicApi.
 */
public final class NeteaseEapi {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final byte[] KEY = "e82ckenh8dichen8".getBytes(UTF8);
    static final String SEP = "-36cd479b6b5-";
    private static final String UA = "Mozilla/5.0 (Linux; Android 9; PCT-AL10) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/70.0.3538.64 HuaweiBrowser/10.0.3.311 Mobile Safari/537.36";

    private NeteaseEapi() {}

    /** POSTs to https://interface3.music.163.com/eapi/… ; path is the "/api/…" form. Returns the body or "". */
    public static String post(String path, Map<String, String> data) throws IOException {
        JSONObject header = cookieHeader();
        JSONObject obj = new JSONObject();
        try {
            for (Map.Entry<String, String> e : data.entrySet()) obj.put(e.getKey(), e.getValue());
            obj.put("header", header.toString());
        } catch (JSONException e) {
            throw new IOException(e.getMessage());
        }
        StringBuilder cookie = new StringBuilder();
        for (Iterator<String> it = header.keys(); it.hasNext(); ) {
            String k = it.next();
            if (cookie.length() > 0) cookie.append("; ");
            cookie.append(k).append('=').append(header.optString(k, ""));
        }
        String[][] headers = {{"User-Agent", UA}, {"Referer", "https://music.163.com/"}, {"Cookie", cookie.toString()}};
        String url = "https://interface3.music.163.com/e" + path.substring(1);
        Http.Response r = Http.post(url, headers, "params=" + params(path, obj.toString()),
                "application/x-www-form-urlencoded", 8000, 12000);
        if (r.code < 200 || r.code >= 300) throw new IOException("HTTP " + r.code);
        return r.body;
    }

    private static JSONObject cookieHeader() {
        JSONObject h = new JSONObject();
        long now = System.currentTimeMillis();
        try {
            h.put("__csrf", "");
            h.put("appver", "8.0.0");
            h.put("buildver", String.valueOf(now / 1000));
            h.put("channel", "");
            h.put("deviceId", "");
            h.put("mobilename", "");
            h.put("resolution", "1920x1080");
            h.put("os", "android");
            h.put("osver", "");
            h.put("requestId", now + "_" + String.format(Locale.ROOT, "%04d", (int) (Math.random() * 1000)));
            h.put("versioncode", "140");
            h.put("MUSIC_U", "");
        } catch (JSONException ignored) {
        }
        return h;
    }

    /** The encrypted "params" form value (upper-case hex). */
    static String params(String path, String json) throws IOException {
        String digest = md5Hex("nobody" + path + "use" + json + "md5forencrypt");
        byte[] plain = (path + SEP + json + SEP + digest).getBytes(UTF8);
        try {
            Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"));
            byte[] enc = c.doFinal(plain);
            StringBuilder sb = new StringBuilder(enc.length * 2);
            for (byte b : enc) sb.append(String.format(Locale.ROOT, "%02X", b & 0xFF));
            return sb.toString();
        } catch (GeneralSecurityException e) {
            throw new IOException("eapi: " + e.getMessage());
        }
    }

    /** Test helper: decrypts a "params" value. */
    static String decryptParams(String hex) throws GeneralSecurityException {
        byte[] enc = new byte[hex.length() / 2];
        for (int i = 0; i < enc.length; i++) enc[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        Cipher c = Cipher.getInstance("AES/ECB/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"));
        return new String(c.doFinal(enc), UTF8);
    }

    static String md5Hex(String s) throws IOException {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(UTF8));
            StringBuilder sb = new StringBuilder(32);
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
            return sb.toString();
        } catch (GeneralSecurityException e) {
            throw new IOException("md5: " + e.getMessage());
        }
    }
}
