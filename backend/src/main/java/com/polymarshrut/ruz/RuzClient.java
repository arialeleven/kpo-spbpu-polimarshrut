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
        List<GroupInfo> result = new ArrayList<>();
        String groupsArr = extractArrayValue(json, "groups");
        if (groupsArr == null) {
            return result;
        }
        for (String obj : splitTopLevelObjects(groupsArr)) {
            GroupInfo g = parseGroupObject(obj, null);
            if (g != null) {
                result.add(g);
            }
        }
        return result;
    }

    private GroupInfo parseSingleGroup(String json, int groupId, GroupInfo fallback) {
        String groupObj = extractObjectValue(json, "group");
        if (groupObj != null) {
            GroupInfo parsed = parseGroupObject(groupObj, fallback);
            if (parsed != null) {
                return parsed;
            }
        }
        return fallback != null ? fallback : new GroupInfo(groupId, "Группа " + groupId, "");
    }

    private GroupInfo parseGroupObject(String obj, GroupInfo fallback) {
        Integer id = extractIntField(obj, "id");
        String name = extractStringField(obj, "name");
        if (id == null || name == null || name.isBlank()) {
            return null;
        }
        String facultyObj = extractObjectValue(obj, "faculty");
        String faculty = "";
        if (facultyObj != null) {
            String abbr = extractStringField(facultyObj, "abbr");
            String full = extractStringField(facultyObj, "name");
            faculty = (abbr != null && !abbr.isBlank()) ? abbr : (full != null ? full : "");
        } else {
            String directFaculty = extractStringField(obj, "faculty");
            if (directFaculty != null) {
                faculty = directFaculty;
            }
        }
        if (faculty.isBlank() && fallback != null && fallback.faculty() != null) {
            faculty = fallback.faculty();
        }
        return new GroupInfo(id, name, faculty);
    }

    private List<LessonInfo> parseLessons(String json) {
        List<LessonInfo> lessons = new ArrayList<>();
        String daysArr = extractArrayValue(json, "days");
        if (daysArr == null) {
            return lessons;
        }

        for (String dayObj : splitTopLevelObjects(daysArr)) {
            String dateStr = extractStringField(dayObj, "date");
            if (dateStr == null || dateStr.isBlank()) {
                continue;
            }
            LocalDate dayDate;
            try {
                dayDate = LocalDate.parse(dateStr);
            } catch (DateTimeParseException e) {
                continue;
            }

            String dayLessonsArr = extractArrayValue(dayObj, "lessons");
            if (dayLessonsArr == null) {
                continue;
            }

            for (String lessonObj : splitTopLevelObjects(dayLessonsArr)) {
                String subject = extractStringField(lessonObj, "subject");
                if (subject == null) {
                    subject = "";
                }
                LocalTime start = parseTime(extractStringField(lessonObj, "time_start"), LocalTime.of(8, 0));
                LocalTime end = parseTime(extractStringField(lessonObj, "time_end"), LocalTime.of(9, 40));

                String type = "";
                String typeObj = extractObjectValue(lessonObj, "typeObj");
                if (typeObj != null) {
                    String tName = extractStringField(typeObj, "name");
                    String tAbbr = extractStringField(typeObj, "abbr");
                    type = (tName != null && !tName.isBlank()) ? tName : (tAbbr != null ? tAbbr : "");
                }
                if (type.isBlank()) {
                    String directType = extractStringField(lessonObj, "type");
                    if (directType != null) {
                        type = directType;
                    }
                }

                String teacher = "";
                String teachersArr = extractArrayValue(lessonObj, "teachers");
                if (teachersArr != null) {
                    List<String> teacherObjs = splitTopLevelObjects(teachersArr);
                    if (!teacherObjs.isEmpty()) {
                        String fullName = extractStringField(teacherObjs.get(0), "full_name");
                        if (fullName != null) {
                            teacher = fullName;
                        }
                    }
                }

                String room = "";
                Integer buildingId = extractIntField(lessonObj, "building_id");
                String auditoriesArr = extractArrayValue(lessonObj, "auditories");
                if (auditoriesArr != null) {
                    List<String> audObjs = splitTopLevelObjects(auditoriesArr);
                    if (!audObjs.isEmpty()) {
                        String firstAud = audObjs.get(0);
                        String audName = extractStringField(firstAud, "name");
                        if (audName != null) {
                            room = audName;
                        }
                        if (buildingId == null) {
                            String bObj = extractObjectValue(firstAud, "building");
                            if (bObj != null) {
                                buildingId = extractIntField(bObj, "id");
                            }
                        }
                    }
                }
                if (buildingId == null) {
                    String bObj = extractObjectValue(lessonObj, "building");
                    if (bObj != null) {
                        buildingId = extractIntField(bObj, "id");
                    }
                }

                lessons.add(new LessonInfo(dayDate, start, end, subject, type, teacher, buildingId, room));
            }
        }
        return lessons;
    }

    private LocalTime parseTime(String raw, LocalTime def) {
        if (raw == null || raw.isBlank()) {
            return def;
        }
        try {
            return LocalTime.parse(raw.length() == 4 ? "0" + raw : raw);
        } catch (DateTimeParseException e) {
            return def;
        }
    }

    private String extractObjectValue(String json, String key) {
        int idx = findKeyValueStart(json, key, '{');
        return idx < 0 ? null : extractBalanced(json, idx, '{', '}');
    }

    private String extractArrayValue(String json, String key) {
        int idx = findKeyValueStart(json, key, '[');
        return idx < 0 ? null : extractBalanced(json, idx, '[', ']');
    }

    private String extractStringField(String json, String key) {
        int colonIdx = findColonForKeyInCurrentObject(json, key);
        if (colonIdx < 0) {
            return null;
        }
        int i = skipWhitespace(json, colonIdx + 1);
        if (i >= json.length() || json.charAt(i) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        i++;
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '\\') {
                if (i >= json.length()) {
                    break;
                }
                char esc = json.charAt(i++);
                switch (esc) {
                    case '"' -> sb.append('"');
                    case '\\' -> sb.append('\\');
                    case '/' -> sb.append('/');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append(' ');
                    case 'r' -> sb.append(' ');
                    case 't' -> sb.append(' ');
                    case 'u' -> {
                        if (i + 4 <= json.length()) {
                            try {
                                sb.append((char) Integer.parseInt(json.substring(i, i + 4), 16));
                                i += 4;
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                    default -> sb.append(esc);
                }
            } else if (c == '"') {
                return sb.toString();
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    private Integer extractIntField(String json, String key) {
        int colonIdx = findColonForKeyInCurrentObject(json, key);
        if (colonIdx < 0) {
            return null;
        }
        int i = skipWhitespace(json, colonIdx + 1);
        int start = i;
        if (i < json.length() && json.charAt(i) == '-') {
            i++;
        }
        while (i < json.length() && Character.isDigit(json.charAt(i))) {
            i++;
        }
        if (i == start || (i == start + 1 && json.charAt(start) == '-')) {
            return null;
        }
        try {
            return Integer.parseInt(json.substring(start, i));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private int findKeyValueStart(String json, String key, char expectedOpen) {
        int colonIdx = findColonForKeyInCurrentObject(json, key);
        if (colonIdx < 0) {
            return -1;
        }
        int i = skipWhitespace(json, colonIdx + 1);
        return (i < json.length() && json.charAt(i) == expectedOpen) ? i : -1;
    }

    private int findColonForKeyInCurrentObject(String json, String key) {
        int braceDepth = 0;
        int bracketDepth = 0;
        boolean inString = false;
        int i = 0;
        while (i < json.length()) {
            char c = json.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i += 2;
                    continue;
                }
                if (c == '"') {
                    inString = false;
                }
                i++;
                continue;
            }
            if (c == '{') {
                braceDepth++;
                i++;
                continue;
            }
            if (c == '}') {
                braceDepth--;
                i++;
                continue;
            }
            if (c == '[') {
                bracketDepth++;
                i++;
                continue;
            }
            if (c == ']') {
                bracketDepth--;
                i++;
                continue;
            }
            if (c == '"') {
                int strStart = i;
                String candidate = readRawString(json, i);
                if (candidate == null) {
                    break;
                }
                i = nextIndexAfterString(json, strStart);
                int afterWs = skipWhitespace(json, i);
                if (braceDepth == 1 && bracketDepth == 0
                        && key.equals(candidate)
                        && afterWs < json.length()
                        && json.charAt(afterWs) == ':') {
                    return afterWs;
                }
                continue;
            }
            i++;
        }
        return -1;
    }

    private String readRawString(String json, int quoteIndex) {
        if (quoteIndex >= json.length() || json.charAt(quoteIndex) != '"') {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        int i = quoteIndex + 1;
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '\\') {
                if (i >= json.length()) return null;
                char esc = json.charAt(i++);
                if (esc == '"') sb.append('"');
                else if (esc == '\\') sb.append('\\');
                else sb.append(esc);
            } else if (c == '"') {
                return sb.toString();
            } else {
                sb.append(c);
            }
        }
        return null;
    }

    private int nextIndexAfterString(String json, int quoteIndex) {
        int i = quoteIndex + 1;
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                return i;
            }
        }
        return json.length();
    }

    private String extractBalanced(String json, int openIndex, char openChar, char closeChar) {
        int depth = 0;
        boolean inString = false;
        for (int i = openIndex; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == openChar) {
                depth++;
            } else if (c == closeChar) {
                depth--;
                if (depth == 0) {
                    return json.substring(openIndex, i + 1);
                }
            }
        }
        return null;
    }

    private List<String> splitTopLevelObjects(String arrayJson) {
        List<String> items = new ArrayList<>();
        int i = skipWhitespace(arrayJson, 0);
        if (i >= arrayJson.length() || arrayJson.charAt(i) != '[') {
            return items;
        }
        i++;
        while (i < arrayJson.length()) {
            i = skipWhitespace(arrayJson, i);
            if (i >= arrayJson.length()) break;
            char c = arrayJson.charAt(i);
            if (c == ']') break;
            if (c == ',') {
                i++;
                continue;
            }
            if (c == '{') {
                String obj = extractBalanced(arrayJson, i, '{', '}');
                if (obj != null) {
                    items.add(obj);
                    i += obj.length();
                    continue;
                }
            }
            i++;
        }
        return items;
    }

    private int skipWhitespace(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }
}
