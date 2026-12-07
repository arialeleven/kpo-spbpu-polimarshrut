package com.polymarshrut.model;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.StringJoiner;

public final class ScheduleModels {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm");

    private ScheduleModels() {
    }

    public record GroupInfo(
            int id,
            String name,
            String faculty
    ) {
    }

    public record LessonInfo(
            LocalDate day,
            LocalTime timeStart,
            LocalTime timeEnd,
            String subject,
            String lessonType,
            String teacher,
            Integer buildingId,
            String room
    ) {
    }

    public record WeekSyncInfo(
            Timestamp fetchedAt,
            String status
    ) {
    }

    public record FetchedWeek(
            GroupInfo group,
            List<LessonInfo> lessons
    ) {
        public FetchedWeek {
            lessons = List.copyOf(lessons);
        }
    }

    public record DayScheduleResult(
            GroupInfo group,
            LocalDate date,
            Instant fetchedAt,
            List<LessonInfo> lessons
    ) {
        public DayScheduleResult {
            lessons = List.copyOf(lessons);
        }
    }

    public static class UpstreamUnavailableException extends Exception {

        public UpstreamUnavailableException(String message) {
            super(message);
        }

        public UpstreamUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static String toGroupsJson(List<GroupInfo> groups) {
        StringJoiner result = new StringJoiner(",", "[", "]");

        for (GroupInfo group : groups) {
            result.add(toGroupJson(group));
        }

        return result.toString();
    }

    public static String toDayJson(DayScheduleResult result) {
        StringJoiner lessons = new StringJoiner(",", "[", "]");

        for (LessonInfo lesson : result.lessons()) {
            lessons.add(toLessonJson(lesson));
        }

        return "{"
                + "\"group\":" + toGroupJson(result.group()) + ","
                + "\"date\":" + quote(result.date().toString()) + ","
                + "\"fetchedAt\":" + quote(
                result.fetchedAt() == null
                        ? null
                        : result.fetchedAt().toString()
        ) + ","
                + "\"lessons\":" + lessons
                + "}";
    }

    private static String toGroupJson(GroupInfo group) {
        return "{"
                + "\"id\":" + group.id() + ","
                + "\"name\":" + quote(group.name()) + ","
                + "\"faculty\":" + quote(group.faculty())
                + "}";
    }

    private static String toLessonJson(LessonInfo lesson) {
        return "{"
                + "\"start\":" + quote(formatTime(lesson.timeStart())) + ","
                + "\"end\":" + quote(formatTime(lesson.timeEnd())) + ","
                + "\"subject\":" + quote(lesson.subject()) + ","
                + "\"type\":" + quote(lesson.lessonType()) + ","
                + "\"teacher\":" + quote(lesson.teacher()) + ","
                + "\"buildingId\":" + (
                lesson.buildingId() == null
                        ? "null"
                        : lesson.buildingId().toString()
        ) + ","
                + "\"room\":" + quote(lesson.room())
                + "}";
    }

    private static String formatTime(LocalTime time) {
        return time == null ? null : time.format(TIME_FORMAT);
    }

    private static String quote(String value) {
        if (value == null) {
            return "null";
        }

        StringBuilder json = new StringBuilder(value.length() + 2);
        json.append('"');

        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);

            switch (ch) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (ch < 0x20 || Character.isSurrogate(ch)) {
                        json.append("\\u");
                        String hex = Integer.toHexString(ch);
                        json.append("0".repeat(4 - hex.length()));
                        json.append(hex);
                    } else {
                        json.append(ch);
                    }
                }
            }
        }

        return json.append('"').toString();
    }
}