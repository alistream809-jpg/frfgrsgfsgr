package com.mineai;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class Api {
    public static class ApiError extends RuntimeException {
        public ApiError(String m) { super(m); }
    }

    private static final ExecutorService EX = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MineAI-Net"); t.setDaemon(true); return t;
    });

    private static final String SYS = "You are MineAI, a helpful assistant for a Minecraft Java Edition 1.20.1 player. "
            + "Help with gameplay, crafting, commands, survival tips and mods. Be concise. "
            + "Reply in the language the player writes in. You cannot perform actions in the game; only give advice "
            + "and, when asked, show commands the player can type themselves. Do not use markdown formatting.";

    public static CompletableFuture<String> ask(List<String[]> hist, String ctx) {
        final String p = Cfg.provider(), key = Cfg.key(p), model = Cfg.model(p);
        return CompletableFuture.supplyAsync(() -> {
            if (key.isBlank()) throw new ApiError("API key is missing. Open API settings.");
            if (!model.matches("[A-Za-z0-9._\\-]+")) throw new ApiError("Invalid model name.");
            try {
                return call(p, key, model, hist, ctx);
            } catch (ApiError e) { throw e;
            } catch (SocketTimeoutException e) { throw new ApiError("Timeout: the server did not respond.");
            } catch (IOException e) { throw new ApiError("Network error (" + e.getClass().getSimpleName() + "). Check your internet.");
            } catch (RuntimeException e) { throw new ApiError("Unexpected response from the API.");
            }
        }, EX);
    }

    static JsonObject o(Object... kv) {
        JsonObject j = new JsonObject();
        for (int i = 0; i < kv.length; i += 2) {
            String k = (String) kv[i]; Object v = kv[i + 1];
            if (v instanceof JsonElement e) j.add(k, e);
            else if (v instanceof Number n) j.addProperty(k, n);
            else j.addProperty(k, String.valueOf(v));
        }
        return j;
    }

    static JsonArray a(JsonElement... els) {
        JsonArray r = new JsonArray();
        for (JsonElement e : els) r.add(e);
        return r;
    }

    private static String call(String p, String key, String model, List<String[]> h, String ctx) throws IOException {
        String sys = ctx.isEmpty() ? Prompts.SYS : Prompts.SYS + "\n" + ctx;
        Map<String, String> hd = new HashMap<>();
        String url;
        JsonObject b;
        if (p.equals("gemini")) {
            url = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent";
            hd.put("x-goog-api-key", key);
            JsonArray c = new JsonArray();
            for (String[] m : h) c.add(o("role", m[0].equals("user") ? "user" : "model", "parts", a(o("text", m[1]))));
            b = o("system_instruction", o("parts", a(o("text", sys))), "contents", c);
        } else if (p.equals("openai")) {
            url = "https://api.openai.com/v1/chat/completions";
            hd.put("Authorization", "Bearer " + key);
            JsonArray c = new JsonArray();
            c.add(o("role", "system", "content", sys));
            for (String[] m : h) c.add(o("role", m[0], "content", m[1]));
            b = o("model", model, "messages", c);
        } else {
            url = "https://api.anthropic.com/v1/messages";
            hd.put("x-api-key", key);
            hd.put("anthropic-version", "2023-06-01");
            JsonArray c = new JsonArray();
            for (String[] m : h) c.add(o("role", m[0], "content", m[1]));
            b = o("model", model, "max_tokens", 1024, "system", sys, "messages", c);
        }
        String resp = post(url, hd, b.toString(), key);
        JsonObject r = JsonParser.parseString(resp).getAsJsonObject();
        StringBuilder sb = new StringBuilder();
        if (p.equals("gemini")) {
            JsonArray cand = r.getAsJsonArray("candidates");
            if (cand != null && cand.size() > 0) {
                JsonObject content = cand.get(0).getAsJsonObject().getAsJsonObject("content");
                if (content != null && content.has("parts"))
                    for (JsonElement e : content.getAsJsonArray("parts")) {
                        JsonObject po = e.getAsJsonObject();
                        if (po.has("text")) sb.append(po.get("text").getAsString());
                    }
            }
        } else if (p.equals("openai")) {
            JsonArray ch = r.getAsJsonArray("choices");
            if (ch != null && ch.size() > 0) {
                JsonElement ct = ch.get(0).getAsJsonObject().getAsJsonObject("message").get("content");
                if (ct != null && !ct.isJsonNull()) sb.append(ct.getAsString());
            }
        } else {
            JsonArray ct = r.getAsJsonArray("content");
            if (ct != null)
                for (JsonElement e : ct) {
                    JsonObject po = e.getAsJsonObject();
                    if (po.has("text")) sb.append(po.get("text").getAsString());
                }
        }
        String out = sb.toString().trim();
        if (out.isEmpty()) throw new ApiError("The AI returned an empty response.");
        return out;
    }

    private static String post(String url, Map<String, String> hd, String body, String key) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        hd.forEach(c::setRequestProperty);
        try (OutputStream os = c.getOutputStream()) { os.write(body.getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String s = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        if (code >= 400) throw new ApiError(describe(code, s, key));
        return s;
    }

    private static String describe(int code, String body, String key) {
        String msg = "";
        try {
            JsonElement er = JsonParser.parseString(body).getAsJsonObject().get("error");
            if (er != null && er.isJsonObject() && er.getAsJsonObject().has("message"))
                msg = er.getAsJsonObject().get("message").getAsString();
            else if (er != null && er.isJsonPrimitive()) msg = er.getAsString();
        } catch (RuntimeException ignored) { }
        if (msg.isEmpty()) msg = body;
        msg = msg.replace(key, "***");
        if (msg.length() > 200) msg = msg.substring(0, 200) + "...";
        if (code == 401 || code == 403 || (code == 400 && msg.toLowerCase().contains("api key")))
            return "Invalid API key or no permission (HTTP " + code + ").";
        if (code == 404) return "Model not found. Change the model name in API settings.";
        if (code == 429) return "Rate limit / quota exceeded. Wait a bit and try again.";
        return "API error HTTP " + code + ": " + msg;
    }
}
