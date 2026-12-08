package com.polymarshrut.service;

import com.polymarshrut.db.ScheduleStore;
import com.polymarshrut.model.ScheduleModels.DayScheduleResult;
import com.polymarshrut.model.ScheduleModels.FetchedWeek;
import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.UpstreamUnavailableException;
import com.polymarshrut.model.ScheduleModels.WeekSyncInfo;
import com.polymarshrut.ruz.RuzClient;

import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

public class ScheduleService {

    private final ScheduleStore repository;
    private final RuzClient ruzClient;
    private final long cacheTtlMinutes;
    private final Clock clock;

    public ScheduleService(ScheduleStore repository, RuzClient ruzClient, long cacheTtlMinutes) {
        this(repository, ruzClient, cacheTtlMinutes, Clock.systemUTC());
    }

    public ScheduleService(ScheduleStore repository, RuzClient ruzClient, long cacheTtlMinutes, Clock clock) {
        this.repository = repository;
        this.ruzClient = ruzClient;
        this.cacheTtlMinutes = cacheTtlMinutes;
        this.clock = clock;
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
        LocalDate weekStart = weekMonday(date);
        GroupInfo group = repository.findGroupById(groupId);
        WeekSyncInfo sync = repository.findWeekSync(groupId, weekStart);

        if (group != null && isCacheFresh(sync)) {
            List<LessonInfo> lessons = repository.loadLessonsForDate(groupId, date);
            return new DayScheduleResult(group, date, sync.fetchedAt().toInstant(), lessons);
        }

        try {
            FetchedWeek fetched = refreshWeekFromUpstream(groupId, weekStart, group);
            if (fetched == null) {
                return null;
            }
            Instant now = Instant.now(clock);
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

    public FetchedWeek refreshWeekFromUpstream(int groupId, LocalDate weekStart, GroupInfo knownGroup)
            throws SQLException, UpstreamUnavailableException {
        FetchedWeek fetched = ruzClient.fetchWeek(groupId, weekStart, knownGroup);
        if (fetched == null) {
            return null;
        }
        repository.upsertGroups(List.of(fetched.group()));
        repository.replaceWeekLessons(groupId, weekStart, fetched.lessons());
        repository.upsertWeekSync(groupId, weekStart, Instant.now(clock), "ok");
        return fetched;
    }

    public int syncActiveGroups(LocalDate baseDate) throws SQLException {
        LocalDate currentWeek = weekMonday(baseDate);
        LocalDate nextWeek = currentWeek.plusWeeks(1);
        List<GroupInfo> groups = repository.findAllGroups();
        int syncedWeeks = 0;

        for (GroupInfo g : groups) {
            for (LocalDate week : List.of(currentWeek, nextWeek)) {
                WeekSyncInfo sync = repository.findWeekSync(g.id(), week);
                if (isCacheFresh(sync)) {
                    continue;
                }
                try {
                    if (refreshWeekFromUpstream(g.id(), week, g) != null) {
                        syncedWeeks++;
                    }
                } catch (UpstreamUnavailableException e) {
                    repository.upsertWeekSync(g.id(), week, Instant.now(clock), "error");
                }
            }
        }
        return syncedWeeks;
    }

    public boolean isCacheFresh(WeekSyncInfo sync) {
        if (sync == null || !"ok".equalsIgnoreCase(sync.status()) || sync.fetchedAt() == null) {
            return false;
        }
        long ageMinutes = Duration.between(sync.fetchedAt().toInstant(), Instant.now(clock)).toMinutes();
        return ageMinutes >= 0 && ageMinutes < cacheTtlMinutes;
    }

    public static LocalDate weekMonday(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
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
