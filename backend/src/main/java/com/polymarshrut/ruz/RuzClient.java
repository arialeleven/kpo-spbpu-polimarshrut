package com.polymarshrut.ruz;

import com.polymarshrut.model.ScheduleModels.FetchedWeek;
import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.UpstreamUnavailableException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RuzClient {

    private final String baseUrl;
    private final HttpClient httpClient;

    public RuzClient(String baseUrl) {
        this.baseUrl = baseUrl;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public List<GroupInfo> searchGroups(String query) throws UpstreamUnavailableException {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String body = get(baseUrl + "/search/groups?q=" + encoded);
        return parseGroups(body);
    }

    public FetchedWeek fetchWeek(int groupId, LocalDate weekStart, GroupInfo knownGroup)
            throws UpstreamUnavailableException {
        String body = get(baseUrl + "/scheduler/" + groupId + "?date=" + weekStart);
        if (body.contains("\"statusCode\":404") || body.contains("\"error\":\"Not Found\"")) {
            return null;
        }
        GroupInfo group = parseSingleGroup(body, groupId, knownGroup);
        List<LessonInfo> lessons = parseLessons(body);
        return new FetchedWeek(group, lessons);
    }

    private String get(String url) throws UpstreamUnavailableException {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() >= 500 || res.statusCode() == 429) {
                throw new UpstreamUnavailableException("HTTP " + res.statusCode());
            }
            return res.body();
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new UpstreamUnavailableException(e.getMessage());
        }
    }

    private List<GroupInfo> parseGroups(String json) {
        List<GroupInfo> list = new ArrayList<>();
        Matcher m = Pattern.compile("\\{[^{}]*\"id\"\\s*:\\s*(\\d+)[^{}]*\"name\"\\s*:\\s*\"([^\"]+)\"[^{}]*\\}")
                .matcher(json);
        while (m.find()) {
            int id = Integer.parseInt(m.group(1));
            String name = unescape(m.group(2));
            String faculty = extractFaculty(m.group(0));
            list.add(new GroupInfo(id, name, faculty));
        }
        return list;
    }

    private GroupInfo parseSingleGroup(String json, int groupId, GroupInfo fallback) {
        Matcher m = Pattern.compile("\"group\"\\s*:\\s*\\{[^{}]*\"id\"\\s*:\\s*(\\d+)[^{}]*\"name\"\\s*:\\s*\"([^\"]+)\"[^{}]*\\}")
                .matcher(json);
        if (m.find()) {
            return new GroupInfo(
                    Integer.parseInt(m.group(1)),
                    unescape(m.group(2)),
                    extractFaculty(m.group(0))
            );
        }
        return fallback != null ? fallback : new GroupInfo(groupId, "Группа " + groupId, "");
    }

    private List<LessonInfo> parseLessons(String json) {
        List<LessonInfo> lessons = new ArrayList<>();
        Matcher dayMatcher = Pattern.compile("\"date\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"(.*?)(?=\\{\"date\"\\s*:|$)", Pattern.DOTALL)
                .matcher(json);
        while (dayMatcher.find()) {
            LocalDate dayDate = LocalDate.parse(dayMatcher.group(1));
            String dayBlock = dayMatcher.group(2);
            Matcher lessonMatcher = Pattern.compile("\\{[^{}]*\"subject\"\\s*:\\s*\"([^\"]*)\"[^{}]*\\}")
                    .matcher(dayBlock);
            while (lessonMatcher.find()) {
                String obj = lessonMatcher.group(0);
                LocalTime start = parseTime(extractString(obj, "time_start", "08:00"), LocalTime.of(8, 0));
                LocalTime end = parseTime(extractString(obj, "time_end", "09:40"), LocalTime.of(9, 40));
                String subject = unescape(lessonMatcher.group(1));
                String type = unescape(extractNestedOrDirectString(obj, "typeObj", "name", "type", ""));
                String teacher = unescape(extractNestedString(obj, "teachers", "full_name", ""));
                Integer buildingId = extractBuildingId(obj);
                String room = unescape(extractNestedString(obj, "auditories", "name", ""));
                lessons.add(new LessonInfo(dayDate, start, end, subject, type, teacher, buildingId, room));
            }
        }
        return lessons;
    }

    private LocalTime parseTime(String raw, LocalTime def) {
        try {
            return LocalTime.parse(raw);
        } catch (DateTimeParseException e) {
            return def;
        }
    }

    private String extractFaculty(String obj) {
        Matcher m = Pattern.compile("\"faculty\"\\s*:\\s*\\{[^{}]*\"name\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(obj);
        if (m.find()) {
            return unescape(m.group(1));
        }
        return unescape(extractString(obj, "faculty", ""));
    }

    private String extractString(String obj, String key, String def) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(obj);
        return m.find() ? m.group(1) : def;
    }

    private String extractNestedOrDirectString(String obj, String nestedKey, String propKey, String fallbackKey, String def) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(nestedKey) + "\"\\s*:\\s*\\{[^{}]*\"" + Pattern.quote(propKey) + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(obj);
        if (m.find()) {
            return m.group(1);
        }
        return extractString(obj, fallbackKey, def);
    }

    private String extractNestedString(String obj, String arrKey, String propKey, String def) {
        Matcher arr = Pattern.compile("\"" + Pattern.quote(arrKey) + "\"\\s*:\\s*\\[[^\\]]*\"" + Pattern.quote(propKey) + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(obj);
        return arr.find() ? arr.group(1) : def;
    }

    private Integer extractBuildingId(String obj) {
        Matcher m = Pattern.compile("\"building\"\\s*:\\s*\\{[^{}]*\"id\"\\s*:\\s*(\\d+)").matcher(obj);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        Matcher alt = Pattern.compile("\"building_id\"\\s*:\\s*(\\d+)").matcher(obj);
        return alt.find() ? Integer.parseInt(alt.group(1)) : null;
    }

    private String unescape(String s) {
        return s.replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("\\n", " ")
                .replace("\\r", " ");
    }
}
