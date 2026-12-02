package com.polymarshrut;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NginxProxyTest {

    private static final String BASE_URL =
            System.getenv().getOrDefault("BASE_URL", "http://localhost");

    private static HttpClient client;

    @BeforeAll
    static void setUp() {
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Test
    void indexPageIsServedThroughNginx() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("Политех: день по расписанию"),
                "Ожидали заголовок страницы с картой");
    }

    @Test
    void dataJsIsServedThroughNginx() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/data.js"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("CAMPUS_DATA"),
                "Ожидали данные кампуса в data.js");
    }

    @Test
    void searchStubIsProxiedAndNot404() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/groups/search?q=5130904"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());

        assertNotEquals(404, res.statusCode(), "Эндпоинт /api/groups/search не должен возвращать 404");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("5130904/40104"));
    }

    @Test
    void groupDayStubIsProxiedAndNot404() throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + "/api/groups/10001/day?date=2026-12-01"))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();

        HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());

        assertNotEquals(404, res.statusCode(), "Эндпоинт /api/groups/{id}/day не должен возвращать 404");
        assertEquals(200, res.statusCode());
        assertTrue(res.body().contains("2026-12-01"));
    }
}
