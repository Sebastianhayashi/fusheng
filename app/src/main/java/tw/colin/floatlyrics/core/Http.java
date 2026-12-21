package tw.colin.floatlyrics.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/** Minimal blocking HTTP GET (call from a background thread only). */
public final class Http {

    private static final int MAX_BYTES = 3 * 1024 * 1024;

    private Http() {}

    /** Returns the body, or null on HTTP 404. Throws IOException on network / server errors. */
    public static String get(String url, String[][] headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("Accept", "application/json, text/plain, */*");
        if (headers != null) for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        InputStream in = null;
        try {
            int code = c.getResponseCode();
            if (code == 404) return null;
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("response too large");
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            if (in != null) try {
                in.close();
            } catch (IOException ignored) {
            }
            c.disconnect();
        }
    }

    /** GET that also returns the body of an error response (APIs that explain themselves in JSON). */
    public static Response getAny(String url, String[][] headers, int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("Accept", "application/json, text/plain, */*");
        if (headers != null) for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        InputStream in = null;
        try {
            int code = c.getResponseCode();
            in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return new Response(code, "");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("response too large");
                bos.write(buf, 0, n);
            }
            return new Response(code, new String(bos.toByteArray(), "UTF-8"));
        } finally {
            if (in != null) try {
                in.close();
            } catch (IOException ignored) {
            }
            c.disconnect();
        }
    }

    public static final class Response {
        public final int code;
        public final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body == null ? "" : body;
        }
    }

    /** POST that never throws on HTTP errors (the caller wants the error body, e.g. for an API key problem). */
    public static Response post(String url, String[][] headers, String body, String contentType,
                                int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", contentType);
        c.setRequestProperty("Accept", "application/json");
        if (headers != null) for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        InputStream in = null;
        try {
            byte[] data = body.getBytes("UTF-8");
            c.setFixedLengthStreamingMode(data.length);
            java.io.OutputStream out = c.getOutputStream();
            try {
                out.write(data);
            } finally {
                out.close();
            }
            int code = c.getResponseCode();
            in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return new Response(code, "");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("response too large");
                bos.write(buf, 0, n);
            }
            return new Response(code, new String(bos.toByteArray(), "UTF-8"));
        } finally {
            if (in != null) try {
                in.close();
            } catch (IOException ignored) {
            }
            c.disconnect();
        }
    }

    /** Raw bytes (e.g. album artwork). Returns null on 404 or when larger than maxBytes. */
    public static byte[] getBytes(String url, int maxBytes) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        InputStream in = null;
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) return null;
            in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) return null;
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            if (in != null) try {
                in.close();
            } catch (IOException ignored) {
            }
            c.disconnect();
        }
    }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }
}
