package com.polymarshrut;

import com.polymarshrut.db.ScheduleStore;
import com.polymarshrut.model.ScheduleModels.DayScheduleResult;
import com.polymarshrut.model.ScheduleModels.FetchedWeek;
import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.UpstreamUnavailableException;
import com.polymarshrut.model.ScheduleModels.WeekSyncInfo;
import com.polymarshrut.ruz.RuzClient;
import com.polymarshrut.service.ScheduleService;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    @Test
    void returnsCachedLessonsWithoutCallingRuzWhenCacheIsFresh() throws Exception {
        InMemoryScheduleStore store = new InMemoryScheduleStore();
        LocalDate day = LocalDate.of(2026, 12, 7);
        LocalDate monday = ScheduleService.weekMonday(day);

        store.upsertGroups(List.of(new GroupInfo(10001, "5130904/40104", "ИКНК")));
        store.replaceWeekLessons(10001, monday, List.of(
                new LessonInfo(day, LocalTime.of(10, 0), LocalTime.of(11, 40), "КПО", "Лекция", "Петров П.П.", 16, "403")
        ));
        store.upsertWeekSync(10001, monday, FIXED_NOW.minusSeconds(300), "ok");

        RuzClient failingClient = new RuzClient("http://127.0.0.1:1") {
            @Override
            public FetchedWeek fetchWeek(int groupId, LocalDate weekStart, GroupInfo knownGroup) {
                throw new AssertionError("RUZ should not be called when cache is fresh");
            }
        };

        ScheduleService service = new ScheduleService(store, failingClient, 180, FIXED_CLOCK);
        DayScheduleResult res = service.getDaySchedule(10001, day);

        assertNotNull(res);
        assertEquals("5130904/40104", res.group().name());
        assertEquals(1, res.lessons().size());
        assertEquals("КПО", res.lessons().get(0).subject());
    }

    @Test
    void fallsBackToStaleCacheWhenRuzIsUnavailable() throws Exception {
        InMemoryScheduleStore store = new InMemoryScheduleStore();
        LocalDate day = LocalDate.of(2026, 12, 7);
        LocalDate monday = ScheduleService.weekMonday(day);

        store.upsertGroups(List.of(new GroupInfo(10001, "5130904/40104", "ИКНК")));
        store.replaceWeekLessons(10001, monday, List.of(
                new LessonInfo(day, LocalTime.of(12, 0), LocalTime.of(13, 40), "Базы данных", "Практика", "Сидоров С.С.", 1, "235")
        ));
        // Cache expired (10 hours ago)
        store.upsertWeekSync(10001, monday, FIXED_NOW.minusSeconds(36000), "ok");

        RuzClient unavailableClient = new RuzClient("http://127.0.0.1:1") {
            @Override
            public FetchedWeek fetchWeek(int groupId, LocalDate weekStart, GroupInfo knownGroup) throws UpstreamUnavailableException {
                throw new UpstreamUnavailableException("timeout");
            }
        };

        ScheduleService service = new ScheduleService(store, unavailableClient, 180, FIXED_CLOCK);
        DayScheduleResult res = service.getDaySchedule(10001, day);

        assertNotNull(res);
        assertEquals(1, res.lessons().size());
        assertEquals("Базы данных", res.lessons().get(0).subject());
    }

    @Test
    void throwsUpstreamUnavailableWhenCacheEmptyAndRuzDown() {
        InMemoryScheduleStore store = new InMemoryScheduleStore();
        RuzClient unavailableClient = new RuzClient("http://127.0.0.1:1") {
            @Override
            public FetchedWeek fetchWeek(int groupId, LocalDate weekStart, GroupInfo knownGroup) throws UpstreamUnavailableException {
                throw new UpstreamUnavailableException("connection refused");
            }
        };

        ScheduleService service = new ScheduleService(store, unavailableClient, 180, FIXED_CLOCK);
        assertThrows(UpstreamUnavailableException.class,
                () -> service.getDaySchedule(99999, LocalDate.of(2026, 12, 7)));
    }

    static final class InMemoryScheduleStore implements ScheduleStore {
        private final Map<Integer, GroupInfo> groups = new HashMap<>();
        private final Map<String, List<LessonInfo>> weekLessons = new HashMap<>();
        private final Map<String, WeekSyncInfo> syncs = new HashMap<>();

        private String key(int groupId, LocalDate weekStart) {
            return groupId + ":" + weekStart;
        }

        @Override
        public List<GroupInfo> findGroups(String query) {
            return groups.values().stream()
                    .filter(g -> g.name().toLowerCase().contains(query.toLowerCase()))
                    .toList();
        }

        @Override
        public GroupInfo findGroupById(int groupId) {
            return groups.get(groupId);
        }

        @Override
        public List<GroupInfo> findAllGroups() {
            return new ArrayList<>(groups.values());
        }

        @Override
        public void upsertGroups(List<GroupInfo> list) {
            for (GroupInfo g : list) {
                groups.put(g.id(), g);
            }
        }

        @Override
        public WeekSyncInfo findWeekSync(int groupId, LocalDate weekStart) {
            return syncs.get(key(groupId, weekStart));
        }

        @Override
        public void upsertWeekSync(int groupId, LocalDate weekStart, Instant fetchedAt, String status) {
            syncs.put(key(groupId, weekStart), new WeekSyncInfo(Timestamp.from(fetchedAt), status));
        }

        @Override
        public List<LessonInfo> loadLessonsForDate(int groupId, LocalDate date) {
            LocalDate monday = ScheduleService.weekMonday(date);
            return weekLessons.getOrDefault(key(groupId, monday), List.of()).stream()
                    .filter(l -> l.day().equals(date))
                    .toList();
        }

        @Override
        public void replaceWeekLessons(int groupId, LocalDate weekStart, List<LessonInfo> lessons) {
            weekLessons.put(key(groupId, weekStart), new ArrayList<>(lessons));
        }
    }
}
