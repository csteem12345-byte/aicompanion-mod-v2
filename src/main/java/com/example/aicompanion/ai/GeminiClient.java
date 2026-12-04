package com.example.aicompanion.ai;

import com.google.gson.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class GeminiClient {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /** Один запрос «состояние -> JSON с планом действий». */
    public static CompletableFuture<String> askJson(String systemPrompt, String userText) {
        CompanionConfig cfg = CompanionConfig.get();
        if (cfg.apiKey == null || cfg.apiKey.isBlank()) {
            return CompletableFuture.completedFuture("(API-ключ не задан: /companion key <ключ>)");
        }
        JsonObject body = new JsonObject();
        JsonObject sys = new JsonObject();
        JsonArray sysParts = new JsonArray();
        JsonObject sysText = new JsonObject();
        sysText.addProperty("text", systemPrompt);
        sysParts.add(sysText);
        sys.add("parts", sysParts);
        body.add("systemInstruction", sys);

        JsonArray contents = new JsonArray();
        JsonObject c = new JsonObject();
        c.addProperty("role", "user");
        JsonArray parts = new JsonArray();
        JsonObject p = new JsonObject();
        p.addProperty("text", userText);
        parts.add(p);
        c.add("parts", parts);
        contents.add(c);
        body.add("contents", contents);

        JsonObject gen = new JsonObject();
        gen.addProperty("responseMimeType", "application/json");
        gen.addProperty("temperature", 0.8);
        body.add("generationConfig", gen);

        final String json = body.toString();
        final String model = cfg.model;
        final String key = cfg.apiKey.trim();
        return CompletableFuture.supplyAsync(() -> send(model, key, json));
    }

    /** До 3 попыток: при 429/500/503 и при сетевых сбоях. */
    private static String send(String model, String key, String json) {
        String last = "(неизвестная ошибка)";
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent"))
                        .timeout(Duration.ofSeconds(60))
                        .header("Content-Type", "application/json")
                        .header("x-goog-api-key", key)
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                int code = resp.statusCode();
                if (code == 200) {
                    return parseAnswer(resp.body());
                }
                last = "(ошибка Gemini " + code + ": " + errorMessage(resp.body()) + ")";
                if (code != 429 && code != 500 && code != 503) {
                    return last;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "(запрос прерван)";
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "" : ": " + e.getMessage();
                last = "(нет связи с Gemini - " + e.getClass().getSimpleName() + msg + ")";
            }
            if (attempt < 3) {
                try { Thread.sleep(2500L * attempt); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return last;
                }
            }
        }
        return last;
    }

    private static String parseAnswer(String body) {
        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            JsonArray parts = json.getAsJsonArray("candidates").get(0).getAsJsonObject()
                    .getAsJsonObject("content").getAsJsonArray("parts");
            StringBuilder sb = new StringBuilder();
            for (JsonElement el : parts) {
                JsonObject po = el.getAsJsonObject();
                if (po.has("text")) sb.append(po.get("text").getAsString());
            }
            String s = sb.toString().trim();
            return s.isEmpty() ? "(пустой ответ)" : s;
        } catch (Exception e) {
            return "(пустой или заблокированный ответ)";
        }
    }

    private static String errorMessage(String body) {
        try {
            String m = JsonParser.parseString(body).getAsJsonObject()
                    .getAsJsonObject("error").get("message").getAsString();
            return m.length() > 140 ? m.substring(0, 140) + "..." : m;
        } catch (Exception e) {
            return "без подробностей";
        }
    }
}
