package com.polymarshrut.api;

import com.polymarshrut.model.ScheduleModels;
import com.polymarshrut.model.ScheduleModels.DayScheduleResult;
import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.UpstreamUnavailableException;
import com.polymarshrut.service.ScheduleService;
import com.polymarshrut.sync.BackgroundSyncWorker;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ScheduleApiHandler {

    private final ScheduleService service;
    private final BackgroundSyncWorker syncWorker;

    public ScheduleApiHandler(ScheduleService service) {
        this(service, null);
    }

    public ScheduleApiHandler(ScheduleService service, BackgroundSyncWorker syncWorker) {
        this.service = service;
        this.syncWorker = syncWorker;
    }

    public void handleHealth(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"method not allowed\"}");
            return;
        }
        String syncState = syncWorker != null ? escapeJson(syncWorker.getLastRunStatus()) : "disabled";
        int updated = syncWorker != null ? syncWorker.getLastSyncedWeeks() : 0;
        sendJson(ex, 200, "{\"status\":\"ok\",\"sync\":\"" + syncState + "\",\"lastSyncedWeeks\":" + updated + "}");
    }

    public void handleSearch(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"error\":\"method not allowed\"}");
            return;
        }
        String query = parseQuery(ex.getRequestURI()).getOrDefault("q", "").trim();
        if (query.isEmpty() || query.length() > 64) {
            sendJson(ex, 400, "{\"error\":\"invalid q parameter\"}");
            return;
        }

        try {
            List<GroupInfo> groups = service.searchGroups(query);
            sendJson(ex, 200, ScheduleModels.toGroupsJson(groups));
        } catch (UpstreamUnavailableException e) {
            sendJson(ex, 502, "{\"error\":\"ruz api unavailable\"}");
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(ex, 500, "{\"error\":\"database error\"}");
        }
    }

    public void handleGroupDay(HttpExchange ex) throws IOException {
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
        if (groupId <= 0) {
            sendJson(ex, 404, "{\"error\":\"group not found\"}");
            return;
        }

        String dateStr = parseQuery(ex.getRequestURI()).get("date");
        LocalDate date = LocalDate.now();
        if (dateStr != null && !dateStr.isBlank()) {
            try {
                date = LocalDate.parse(dateStr);
            } catch (DateTimeParseException e) {
                sendJson(ex, 400, "{\"error\":\"invalid date, expected YYYY-MM-DD\"}");
                return;
            }
        }

        try {
            DayScheduleResult result = service.getDaySchedule(groupId, date);
            if (result == null) {
                sendJson(ex, 404, "{\"error\":\"group not found\"}");
                return;
            }
            sendJson(ex, 200, ScheduleModels.toDayJson(result));
        } catch (UpstreamUnavailableException e) {
            sendJson(ex, 502, "{\"error\":\"ruz api unavailable and cache is empty\"}");
        } catch (SQLException e) {
            e.printStackTrace();
            sendJson(ex, 500, "{\"error\":\"database error\"}");
        }
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private Map<String, String> parseQuery(URI uri) {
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

    private void sendJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
