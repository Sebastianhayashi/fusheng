package tw.colin.floatlyrics.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Any OpenAI-compatible chat completions endpoint: Gemini (…/v1beta/openai), OpenAI, OpenRouter,
 * LM Studio / Ollama running on your own computer, etc. All lines of a song go out in one request
 * as "n|text" and come back as "n|譯文", so the mapping survives the model's formatting quirks.
 */
public final class OpenAiTranslator implements Translator {

    public static final String SYSTEM_PROMPT =
            "你是專業的歌詞翻譯。把使用者給的歌詞逐行翻成自然、口語、符合台灣用語的繁體中文。\n"
                    + "規則：\n"
                    + "1. 每行輸入是「編號|原文」，每行輸出必須是「編號|譯文」，一行對一行，編號不變，不可合併或拆行。\n"
                    + "2. 只輸出翻譯結果，不要解釋、不要加引號、標題或任何其他文字。\n"
                    + "3. 人名、地名、專有名詞可保留原文；已經是中文的行照抄。";

    public static final String ROMAJI_PROMPT =
            "你是日文羅馬拼音專家。把使用者給的每一行日文歌詞轉成羅馬拼音（平文式 Hepburn）。\n"
                    + "規則：\n"
                    + "1. 每行輸入是「編號|原文」，每行輸出必須是「編號|羅馬音」，一行對一行，編號不變。\n"
                    + "2. 全部小寫，單字之間用空格分開；長音用重複母音（例：kyou、arigatou），不要用長音符號。\n"
                    + "3. 助詞「は」寫 wa、「へ」寫 e、「を」寫 o；漢字依歌詞的實際唸法。\n"
                    + "4. 英文或本來就是羅馬字的部分照抄；只輸出結果，不要解釋。";

    private static final Pattern NUMBERED = Pattern.compile("^\\s*(\\d{1,4})\\s*[|｜]\\s*(.*)$");

    private final String base;
    private final String key;
    private final String model;

    public OpenAiTranslator(String base, String key, String model) {
        this.base = base == null ? "" : base.trim();
        this.key = key == null ? "" : key.trim();
        this.model = model == null ? "" : model.trim();
    }

    @Override
    public String id() {
        return "ai";
    }

    public static String endpoint(String base) {
        String b = base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (b.endsWith("/chat/completions")) return b;
        return b + "/chat/completions";
    }

    @Override
    public List<String> translate(List<String> lines) throws IOException {
        return ask(SYSTEM_PROMPT, lines);
    }

    @Override
    public List<String> romanize(List<String> lines) throws IOException {
        List<String> out = ask(ROMAJI_PROMPT, lines);
        for (int i = 0; i < out.size(); i++) out.set(i, TextNorm.cleanRomaji(out.get(i)));
        return out;
    }

    /**
     * Endpoints + models that only take their own default temperature (newer OpenAI models answer
     * "Unsupported value: 'temperature' does not support 0.3 with this model").
     */
    private static final Set<String> NO_TEMPERATURE = Collections.synchronizedSet(new HashSet<String>());

    private List<String> ask(String systemPrompt, List<String> lines) throws IOException {
        if (base.isEmpty()) throw new IOException("尚未設定 AI 的網址");
        StringBuilder user = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            user.append(i + 1).append('|').append(lines.get(i).replace('\n', ' ')).append('\n');
        }
        String k = endpoint(base) + "\n" + model;
        boolean plain = NO_TEMPERATURE.contains(k);
        Http.Response resp = post(systemPrompt, user.toString(), !plain);
        if (resp.code == 400 && !plain && rejectsTemperature(resp.body)) {
            NO_TEMPERATURE.add(k);              // asked again with the model's own default, and remembered
            resp = post(systemPrompt, user.toString(), false);
        }
        if (resp.code < 200 || resp.code >= 300) {
            throw new IOException("HTTP " + resp.code + (errorMessage(resp.body).isEmpty() ? "" : "：" + errorMessage(resp.body)));
        }
        String content = parseContent(resp.body);
        if (content == null) throw new IOException("AI 回傳格式看不懂");
        return parseNumbered(content, lines.size());
    }

    /** One chat request; temperature 0.3 keeps translations steady on the models that take it. */
    private Http.Response post(String systemPrompt, String user, boolean temperature) throws IOException {
        String body;
        try {
            JSONObject req = new JSONObject();
            if (!model.isEmpty()) req.put("model", model);
            if (temperature) req.put("temperature", 0.3);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            msgs.put(new JSONObject().put("role", "user").put("content", user));
            req.put("messages", msgs);
            body = req.toString();
        } catch (JSONException e) {
            throw new IOException("request build failed");
        }
        String[][] headers = key.isEmpty() ? null : new String[][]{{"Authorization", "Bearer " + key}};
        return Http.post(endpoint(base), headers, body, "application/json; charset=utf-8", 15000, 150000);
    }

    /** An error answer about the temperature parameter. */
    static boolean rejectsTemperature(String body) {
        return body != null && body.toLowerCase(java.util.Locale.ROOT).contains("temperature");
    }

    /** choices[0].message.content */
    public static String parseContent(String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONArray choices = o.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return null;
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            if (msg == null || msg.isNull("content")) return null;
            return msg.optString("content", null);
        } catch (JSONException e) {
            return null;
        }
    }

    /** Pulls a readable message out of an error body ({"error":{"message":…}} or [{"error":…}]). */
    public static String errorMessage(String body) {
        if (body == null) return "";
        String b = body.trim();
        try {
            if (b.startsWith("[")) {
                JSONArray a = new JSONArray(b);
                if (a.length() > 0 && a.optJSONObject(0) != null) b = a.getJSONObject(0).toString();
            }
            JSONObject o = new JSONObject(b);
            JSONObject err = o.optJSONObject("error");
            String m = err != null ? err.optString("message", "") : o.optString("message", "");
            return m.length() > 160 ? m.substring(0, 160) + "…" : m;
        } catch (JSONException e) {
            return b.length() > 120 ? b.substring(0, 120) + "…" : b;
        }
    }

    /** "n|text" lines → list of size n (missing lines stay null). Tolerates ``` fences and blank lines. */
    public static List<String> parseNumbered(String content, int n) {
        List<String> out = new ArrayList<String>(Collections.nCopies(n, (String) null));
        for (String raw : content.replace("\r", "").split("\n")) {
            String line = raw.trim();
            if (line.startsWith("```")) continue;
            Matcher m = NUMBERED.matcher(line);
            if (!m.matches()) continue;
            int idx = Integer.parseInt(m.group(1)) - 1;
            String text = m.group(2).trim();
            if (idx >= 0 && idx < n && !text.isEmpty() && out.get(idx) == null) out.set(idx, text);
        }
        return out;
    }
}
