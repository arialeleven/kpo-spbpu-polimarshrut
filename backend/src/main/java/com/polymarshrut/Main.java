package com.polymarshrut;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;

public class Main {
    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);

        server.createContext("/api/groups/search", Main::handleSearch);
        server.createContext("/api/groups/", Main::handleGroupDay);

        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Stub server started on port " + port);
    }

    private static void handleSearch(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"method not allowed\"}");
            return;
        }
        Map<String, String> q = parseQuery(ex.getRequestURI());
        String query = q.getOrDefault("q", "").trim();
        if (query.isEmpty()) {
            sendJson(ex, 400, "{\"error\":\"missing q parameter\"}");
            return;
        }
        String json = "[{\"id\":10001,\"name\":\"5130904/40104\",\"faculty\":\"ИКНТ\"}]";
        sendJson(ex, 200, json);
    }

    private static void handleGroupDay(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"method not allowed\"}");
            return;
        }
        String[] parts = ex.getRequestURI().getPath().split("/");
        if (parts.length != 5 || !"day".equals(parts[4])) {
            sendJson(ex, 404, "{\"error\":\"not found\"}");
            return;
        }
        int groupId;
        try {
            groupId = Integer.parseInt(parts[3]);
        } catch (NumberFormatException e) {
            sendJson(ex, 400, "{\"error\":\"invalid group id\"}");
            return;
        }
        Map<String, String> q = parseQuery(ex.getRequestURI());
        String dateStr = q.get("date");
        LocalDate date = LocalDate.now();
        if (dateStr != null && !dateStr.isBlank()) {
            try {
                date = LocalDate.parse(dateStr);
            } catch (DateTimeParseException e) {
                sendJson(ex, 400, "{\"error\":\"invalid date, expected YYYY-MM-DD\"}");
                return;
            }
        }
        if (groupId <= 0) {
            sendJson(ex, 404, "{\"error\":\"group not found\"}");
            return;
        }

        String json = """
                {
                  "group": {"id": %d, "name": "5130904/40104", "faculty": "ИКНТ"},
                  "date": "%s",
                  "fetchedAt": "%s",
                  "lessons": [
                    {
                      "start": "08:00",
                      "end": "09:40",
                      "subject": "Заглушка: Иностранный язык",
                      "type": "Практика",
                      "teacher": "Иванов И. И.",
                      "buildingId": 16,
                      "room": "403"
                    }
                  ]
                }
                """.formatted(groupId, date, Instant.now());
        sendJson(ex, 200, json);
    }

    private static Map<String, String> parseQuery(URI uri) {
        Map<String, String> map = new HashMap<>();
        String raw = uri.getRawQuery();
        if (raw == null || raw.isBlank()) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                map.put(
                        URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8)
                );
            }
        }
        return map;
    }

    private static void sendJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}