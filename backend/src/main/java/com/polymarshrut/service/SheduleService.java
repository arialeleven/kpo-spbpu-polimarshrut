package com.polymarshrut.service;

import com.polymarshrut.db.ScheduleRepository;
import com.polymarshrut.model.ScheduleModels.DayScheduleResult;
import com.polymarshrut.model.ScheduleModels.FetchedWeek;
import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.UpstreamUnavailableException;
import com.polymarshrut.model.ScheduleModels.WeekSyncInfo;
import com.polymarshrut.ruz.RuzClient;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

public class ScheduleService {

    private final ScheduleRepository repository;
    private final RuzClient ruzClient;
    private final long cacheTtlMinutes;

    public ScheduleService(ScheduleRepository repository, RuzClient ruzClient, long cacheTtlMinutes) {
        this.repository = repository;
        this.ruzClient = ruzClient;
        this.cacheTtlMinutes = cacheTtlMinutes;
    }

    public List<GroupInfo> searchGroups(String query) throws SQLException, UpstreamUnavailableException {
        List<GroupInfo> cached = repository.findGroups(query);
        if (!cached.isEmpty()) {
            return cached;
        }
        List<GroupInfo> remote = ruzClient.searchGroups(query);
        if (!remote.isEmpty()) {
            repository.upsertGroups(remote);
        }
        return remote;
    }

    public DayScheduleResult getDaySchedule(int groupId, LocalDate date)
            throws SQLException, UpstreamUnavailableException {
        LocalDate weekStart = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        GroupInfo group = repository.findGroupById(groupId);
        WeekSyncInfo sync = repository.findWeekSync(groupId, weekStart);

        boolean fresh = sync != null
                && "ok".equalsIgnoreCase(sync.status())
                && sync.fetchedAt() != null
                && Duration.between(sync.fetchedAt().toInstant(), Instant.now()).toMinutes() < cacheTtlMinutes;

        if (group != null && fresh) {
            List<LessonInfo> lessons = repository.loadLessonsForDate(groupId, date);
            return new DayScheduleResult(group, date, sync.fetchedAt().toInstant(), lessons);
        }

        try {
            FetchedWeek fetched = ruzClient.fetchWeek(groupId, weekStart, group);
            if (fetched == null) {
                return null;
            }
            repository.upsertGroups(List.of(fetched.group()));
            repository.replaceWeekLessons(groupId, weekStart, fetched.lessons());
            Instant now = Instant.now();
            repository.upsertWeekSync(groupId, weekStart, now, "ok");

            List<LessonInfo> dayLessons = filterByDate(fetched.lessons(), date);
            return new DayScheduleResult(fetched.group(), date, now, dayLessons);
        } catch (UpstreamUnavailableException ex) {
            if (group != null && sync != null && sync.fetchedAt() != null) {
                List<LessonInfo> fallbackLessons = repository.loadLessonsForDate(groupId, date);
                return new DayScheduleResult(group, date, sync.fetchedAt().toInstant(), fallbackLessons);
            }
            throw ex;
        }
    }

    private List<LessonInfo> filterByDate(List<LessonInfo> lessons, LocalDate date) {
        List<LessonInfo> out = new ArrayList<>();
        for (LessonInfo l : lessons) {
            if (date.equals(l.day())) {
                out.add(l);
            }
        }
        return out;
    }
}
