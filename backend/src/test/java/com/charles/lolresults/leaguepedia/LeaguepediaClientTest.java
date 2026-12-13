package com.charles.lolresults.leaguepedia;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LeaguepediaClientTest {

    private HttpServer server;
    private final List<String> queries = new ArrayList<>();
    private final List<String> responses = new ArrayList<>();
    private final AtomicInteger calls = new AtomicInteger();
    private LeaguepediaClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/export", exchange -> {
            queries.add(URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8));
            int i = calls.getAndIncrement();
            String body = responses.get(Math.min(i, responses.size() - 1));
            int status = body.startsWith("500") ? 500 : 200;
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        client = new LeaguepediaClient(
                "http://127.0.0.1:" + server.getAddress().getPort() + "/export", new long[] {1, 1});
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void lignesEnTexteEtChampsAvecSouligne() {
        responses.add(
                "[{\"Team1\":\"G2 Esports\",\"DateTime UTC\":\"2027-01-15 16:00:00\",\"BestOf\":3,\"MVP\":null}]");

        List<Map<String, String>> rows = client.query("MatchSchedule", "Team1,DateTime_UTC,BestOf,MVP", "1=1");

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0))
                .containsEntry("Team1", "G2 Esports")
                .containsEntry("DateTime_UTC", "2027-01-15 16:00:00")
                .containsEntry("BestOf", "3")
                .containsEntry("MVP", "");
        assertThat(queries.get(0))
                .contains("tables=MatchSchedule")
                .contains("where=1=1")
                .contains("offset=0");
    }

    @Test
    void paginationEtRequetesInDecoupees() {
        String full = "["
                + String.join(
                        ",",
                        IntStream.range(0, 500)
                                .mapToObj(i -> "{\"n\":" + i + "}")
                                .toList()) + "]";
        responses.add(full);
        responses.add("[{\"n\":500}]");
        responses.add("[]");

        List<String> values = new ArrayList<>(
                IntStream.range(0, 61).mapToObj(i -> "Team " + i).toList());
        values.add("Anyone's Legend");
        List<Map<String, String>> rows = client.queryIn("Teams", "n", "OverviewPage", values, "Region='EMEA'");

        assertThat(rows).hasSize(501);
        assertThat(queries).hasSize(3);
        assertThat(queries.get(1)).contains("offset=500");
        assertThat(queries.get(0)).contains("'Anyone''s Legend'").contains(" AND Region='EMEA'");
    }

    @Test
    void reessaieAvantDAbandonner() {
        responses.add("500 erreur");
        responses.add("[{\"ok\":1}]");
        assertThat(client.query("Teams", "ok", "1=1")).hasSize(1);
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void erreurCargoRemonteeApresLesEssais() {
        responses.add("Error: unknown field");
        assertThatThrownBy(() -> client.query("Teams", "nope", "1=1"))
                .isInstanceOf(LeaguepediaUnavailableException.class)
                .hasMessageContaining("Error: unknown field");
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test
    void constructeurParDefaut() {
        assertThat(new LeaguepediaClient()).isNotNull();
        assertThat(LeaguepediaClient.quoted(List.of("a", "b'c"))).isEqualTo("'a','b''c'");
    }
}
