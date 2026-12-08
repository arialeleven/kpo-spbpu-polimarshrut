package com.polymarshrut.db;

import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.WeekSyncInfo;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public interface ScheduleStore {
    List<GroupInfo> findGroups(String query) throws SQLException;
    GroupInfo findGroupById(int groupId) throws SQLException;
    List<GroupInfo> findAllGroups() throws SQLException;
    void upsertGroups(List<GroupInfo> groups) throws SQLException;
    WeekSyncInfo findWeekSync(int groupId, LocalDate weekStart) throws SQLException;
    void upsertWeekSync(int groupId, LocalDate weekStart, Instant fetchedAt, String status) throws SQLException;
    List<LessonInfo> loadLessonsForDate(int groupId, LocalDate date) throws SQLException;
    void replaceWeekLessons(int groupId, LocalDate weekStart, List<LessonInfo> lessons) throws SQLException;
}
