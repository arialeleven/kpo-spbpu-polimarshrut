package com.polymarshrut;

import com.polymarshrut.api.ScheduleApiHandler;
import com.polymarshrut.model.ScheduleModels.FetchedWeek;
import com.polymarshrut.model.ScheduleModels.GroupInfo;
import com.polymarshrut.model.ScheduleModels.LessonInfo;
import com.polymarshrut.model.ScheduleModels.UpstreamUnavailableException;
import com.polymarshrut.ruz.RuzClient;
import com.polymarshrut.service.ScheduleService;
import com.polymarshrut.sync.BackgroundSyncWorker;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleUserStoryIntegrationTest {

    private HttpServer server;
    private BackgroundSyncWorker worker;
    private int port;
    private final AtomicBoolean upstreamOnline = new AtomicBoolean(true);
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() throws Exception {
        ScheduleServiceUnitTest.InMemoryScheduleStore store = new ScheduleServiceUnitTest.InMemoryScheduleStore();
        RuzClient stubRuz = new RuzClient("http://stub.local") {
            @Override
            public List<GroupInfo> searchGroups(String query) throws UpstreamUnavailableException {
                if (!upstreamOnline.get()) {
                    throw new UpstreamUnavailableException("offline");
                }
                if (query.contains("5130904")) {
                    return List.of(new GroupInfo(10001, "5130904/40104", "ИКНК"));
                }
                return List.of();
            }

            @Override
            public FetchedWeek fetchWeek(int groupId, LocalDate weekStart, GroupInfo knownGroup) throws UpstreamUnavailableException {
                if (!upstreamOnline.get()) {
                    throw new UpstreamUnavailableException("offline");
                }
                if (groupId != 10001) {
                    return null;
                }
                LocalDate monday = LocalDate.of(2026, 12, 7);
                return new FetchedWeek(
                        new GroupInfo(10001, "5130904/40104", "ИКНК"),
                        List.of(
                                new LessonInfo(monday, LocalTime.of(10, 0), LocalTime.of(11, 40),
                                        "Конструирование ПО", "Лекция", "Иванов И.И.", 16, "403"),
                                new LessonInfo(monday, LocalTime.of(12, 0), LocalTime.of(13, 40),
                                        "Операционные системы", "Практика", "Петров П.П.", 1, "235")
                        )
                );
            }
        };

        ScheduleService service = new ScheduleService(store, stubRuz, 180);
        worker = new BackgroundSyncWorker(service, 60);
        ScheduleApiHandler handler = new ScheduleApiHandler(service, worker);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/health", handler::handleHealth);
        server.createContext("/api/groups/search", handler::handleSearch);
        server.createContext("/api/groups/", handler::handleGroupDay);
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (worker != null) {
            worker.close();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void fullStudentUserStorySearchFetchAndCachedOfflineRead() throws Exception {
        // 1. Студент ищет свою группу по номеру
        HttpResponse<String> searchRes = get("/api/groups/search?q=5130904");
        assertEquals(200, searchRes.statusCode());
        assertTrue(searchRes.body().contains("5130904/40104"));
        assertTrue(searchRes.body().contains("10001"));

        // 2. Студент запрашивает расписание на день — пары приходят с привязкой к корпусам (buildingId: 16 и 1)
        HttpResponse<String> dayRes = get("/api/groups/10001/day?date=2026-12-07");
        assertEquals(200, dayRes.statusCode());
        assertTrue(dayRes.body().contains("Конструирование ПО"));
        assertTrue(dayRes.body().contains("\"buildingId\":16"));
        assertTrue(dayRes.body().contains("\"buildingId\":1"));

        // 3. Внешний API ruz.spbstu.ru падает, но повторное открытие сайта отдаёт расписание из кэша
        upstreamOnline.set(false);
        HttpResponse<String> cachedRes = get("/api/groups/10001/day?date=2026-12-07");
        assertEquals(200, cachedRes.statusCode());
        assertTrue(cachedRes.body().contains("Операционные системы"));

        // 4. Запрос некэшированной группы при недоступном ruz отдаёт 502, неверные параметры — 400
        HttpResponse<String> badGateway = get("/api/groups/20002/day?date=2026-12-07");
        assertEquals(502, badGateway.statusCode());

        HttpResponse<String> badDate = get("/api/groups/10001/day?date=not-a-date");
        assertEquals(400, badDate.statusCode());
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .GET()
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }
}
