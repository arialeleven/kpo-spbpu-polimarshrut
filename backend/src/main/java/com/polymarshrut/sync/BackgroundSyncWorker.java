package com.polymarshrut.sync;

import com.polymarshrut.service.ScheduleService;

import java.time.LocalDate;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class BackgroundSyncWorker implements AutoCloseable {

    private final ScheduleService service;
    private final long intervalMinutes;
    private final ScheduledExecutorService scheduler;
    private final AtomicInteger lastSyncedWeeks = new AtomicInteger(0);
    private final AtomicReference<String> lastRunStatus = new AtomicReference<>("pending");

    public BackgroundSyncWorker(ScheduleService service, long intervalMinutes) {
        this.service = service;
        this.intervalMinutes = Math.max(1, intervalMinutes);
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ruz-background-sync");
            t.setDaemon(true);
            return t;
        });
    }

    public void start() {
        scheduler.scheduleWithFixedDelay(this::runOnceSafe, 1, intervalMinutes, TimeUnit.MINUTES);
    }

    public void runOnceSafe() {
        try {
            int updated = service.syncActiveGroups(LocalDate.now());
            lastSyncedWeeks.set(updated);
            lastRunStatus.set("ok");
        } catch (Exception e) {
            lastRunStatus.set("error: " + e.getMessage());
        }
    }

    public int getLastSyncedWeeks() {
        return lastSyncedWeeks.get();
    }

    public String getLastRunStatus() {
        return lastRunStatus.get();
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
    }
}
