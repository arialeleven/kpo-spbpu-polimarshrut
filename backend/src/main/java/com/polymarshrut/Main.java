package com.polymarshrut;

import com.polymarshrut.api.ScheduleApiHandler;
import com.polymarshrut.db.ScheduleRepository;
import com.polymarshrut.ruz.RuzClient;
import com.polymarshrut.service.ScheduleService;
import com.polymarshrut.sync.BackgroundSyncWorker;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;

public class Main {

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(env("PORT", "8080"));
        String dbUrl = env("DB_URL", "jdbc:postgresql://db:5432/polymarshrut");
        String dbUser = env("DB_USER", "app");
        String dbPassword = env("DB_PASSWORD", "app");
        String ruzBaseUrl = env("RUZ_BASE_URL", "https://ruz.spbstu.ru/api/v1/ruz");
        long cacheTtlMinutes = Long.parseLong(env("CACHE_TTL_MINUTES", "180"));
        long syncIntervalMinutes = Long.parseLong(env("SYNC_INTERVAL_MINUTES", "60"));

        ScheduleRepository repository = new ScheduleRepository(dbUrl, dbUser, dbPassword);
        RuzClient ruzClient = new RuzClient(ruzBaseUrl);
        ScheduleService service = new ScheduleService(repository, ruzClient, cacheTtlMinutes);
        BackgroundSyncWorker syncWorker = new BackgroundSyncWorker(service, syncIntervalMinutes);
        syncWorker.start();

        ScheduleApiHandler handler = new ScheduleApiHandler(service, syncWorker);

        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.createContext("/api/health", handler::handleHealth);
        server.createContext("/api/groups/search", handler::handleSearch);
        server.createContext("/api/groups/", handler::handleGroupDay);

        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Backend started on port " + port);
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return (v == null || v.isBlank()) ? def : v;
    }
}
