package com.polymarshrut.db;

import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.WeekSyncInfo;

import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class ScheduleRepository implements ScheduleStore {

    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;

    public ScheduleRepository(String dbUrl, String dbUser, String dbPassword) {
        this.dbUrl = dbUrl;
        this.dbUser = dbUser;
        this.dbPassword = dbPassword;
        loadPgDriver();
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    @Override
    public List<GroupInfo> findGroups(String query) throws SQLException {
        String sql = "SELECT id, name, faculty FROM study_group WHERE LOWER(name) LIKE LOWER(?) ORDER BY name LIMIT 20";
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, "%" + query + "%");
            try (ResultSet rs = ps.executeQuery()) {
                List<GroupInfo> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new GroupInfo(rs.getInt("id"), rs.getString("name"), rs.getString("faculty")));
                }
                return out;
            }
        }
    }

    @Override
    public GroupInfo findGroupById(int groupId) throws SQLException {
        String sql = "SELECT id, name, faculty FROM study_group WHERE id = ?";
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new GroupInfo(rs.getInt("id"), rs.getString("name"), rs.getString("faculty"));
                }
                return null;
            }
        }
    }

    @Override
    public List<GroupInfo> findAllGroups() throws SQLException {
        String sql = "SELECT id, name, faculty FROM study_group ORDER BY id LIMIT 200";
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            List<GroupInfo> out = new ArrayList<>();
            while (rs.next()) {
                out.add(new GroupInfo(rs.getInt("id"), rs.getString("name"), rs.getString("faculty")));
            }
            return out;
        }
    }

    @Override
    public void upsertGroups(List<GroupInfo> groups) throws SQLException {
        String sql = """
                INSERT INTO study_group (id, name, faculty)
                VALUES (?, ?, ?)
                ON CONFLICT (id) DO UPDATE
                SET name = EXCLUDED.name,
                    faculty = EXCLUDED.faculty
                """;
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (GroupInfo g : groups) {
                ps.setInt(1, g.id());
                ps.setString(2, g.name());
                ps.setString(3, g.faculty());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    @Override
    public WeekSyncInfo findWeekSync(int groupId, LocalDate weekStart) throws SQLException {
        String sql = "SELECT fetched_at, status FROM week_sync WHERE group_id = ? AND week_start = ?";
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setDate(2, Date.valueOf(weekStart));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new WeekSyncInfo(rs.getTimestamp("fetched_at"), rs.getString("status"));
                }
                return null;
            }
        }
    }

    @Override
    public void upsertWeekSync(int groupId, LocalDate weekStart, Instant fetchedAt, String status) throws SQLException {
        String sql = """
                INSERT INTO week_sync (group_id, week_start, fetched_at, status)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (group_id, week_start) DO UPDATE
                SET fetched_at = EXCLUDED.fetched_at,
                    status = EXCLUDED.status
                """;
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setDate(2, Date.valueOf(weekStart));
            ps.setTimestamp(3, Timestamp.from(fetchedAt));
            ps.setString(4, status);
            ps.executeUpdate();
        }
    }

    @Override
    public List<LessonInfo> loadLessonsForDate(int groupId, LocalDate date) throws SQLException {
        String sql = """
                SELECT day, time_start, time_end, subject, lesson_type, teacher, building_id, room
                FROM lesson
                WHERE group_id = ? AND day = ?
                ORDER BY time_start
                """;
        try (Connection c = openConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setDate(2, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                List<LessonInfo> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(new LessonInfo(
                            rs.getDate("day").toLocalDate(),
                            rs.getTime("time_start").toLocalTime(),
                            rs.getTime("time_end").toLocalTime(),
                            rs.getString("subject"),
                            rs.getString("lesson_type"),
                            rs.getString("teacher"),
                            (Integer) rs.getObject("building_id"),
                            rs.getString("room")
                    ));
                }
                return out;
            }
        }
    }

    @Override
    public void replaceWeekLessons(int groupId, LocalDate weekStart, List<LessonInfo> lessons) throws SQLException {
        LocalDate weekEnd = weekStart.plusDays(6);
        String deleteSql = "DELETE FROM lesson WHERE group_id = ? AND day BETWEEN ? AND ?";
        String insertSql = """
                INSERT INTO lesson (group_id, day, time_start, time_end, subject, lesson_type, teacher, building_id, room)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection c = openConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement del = c.prepareStatement(deleteSql)) {
                    del.setInt(1, groupId);
                    del.setDate(2, Date.valueOf(weekStart));
                    del.setDate(3, Date.valueOf(weekEnd));
                    del.executeUpdate();
                }
                try (PreparedStatement ins = c.prepareStatement(insertSql)) {
                    for (LessonInfo l : lessons) {
                        ins.setInt(1, groupId);
                        ins.setDate(2, Date.valueOf(l.day()));
                        ins.setTime(3, Time.valueOf(l.timeStart()));
                        ins.setTime(4, Time.valueOf(l.timeEnd()));
                        ins.setString(5, l.subject());
                        ins.setString(6, l.lessonType());
                        ins.setString(7, l.teacher());
                        if (l.buildingId() != null) {
                            ins.setInt(8, l.buildingId());
                        } else {
                            ins.setNull(8, Types.INTEGER);
                        }
                        ins.setString(9, l.room());
                        ins.addBatch();
                    }
                    ins.executeBatch();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    private void loadPgDriver() {
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("PostgreSQL JDBC driver not found", e);
        }
    }
}
