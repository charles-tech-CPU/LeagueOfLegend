package com.charles.lolresults.leaguepedia;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Lecture des tables Cargo de Leaguepedia (https://lol.fandom.com, contenu CC BY-SA 3.0) via
 * Special:CargoExport, bien moins limite que api.php pour un usage anonyme. Les erreurs
 * passageres (limitation de debit) sont retentees quelques fois avant d'abandonner.
 */
@Component
public class LeaguepediaClient {

    private static final Logger LOG = LoggerFactory.getLogger(LeaguepediaClient.class);
    private static final String EXPORT = "https://lol.fandom.com/wiki/Special:CargoExport";
    private static final String USER_AGENT = "lol-results/1.0 (projet personnel non commercial)";
    private static final int PAGE_SIZE = 500;
    /** Valeurs par requete pour un filtre "IN (...)" : l'URL reste de taille raisonnable. */
    private static final int IN_CHUNK = 60;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final String exportUrl;
    private final long[] retryDelaysMs;

    public LeaguepediaClient() {
        this(EXPORT, new long[] {3_000, 10_000, 30_000});
    }

    /** Pour les tests : autre adresse, delais entre les essais (un essai de plus que de delais). */
    LeaguepediaClient(String exportUrl, long[] retryDelaysMs) {
        this.exportUrl = exportUrl;
        this.retryDelaysMs = retryDelaysMs.clone();
    }

    /** Toutes les lignes d'une requete Cargo (pagination comprise), valeurs en texte ("" si vide). */
    public List<Map<String, String>> query(String tables, String fields, String where) {
        List<Map<String, String>> rows = new ArrayList<>();
        for (int offset = 0; ; offset += PAGE_SIZE) {
            List<Map<String, String>> batch = fetchPage(tables, fields, where, offset);
            rows.addAll(batch);
            if (batch.size() < PAGE_SIZE) {
                return rows;
            }
        }
    }

    /**
     * Lignes dont la colonne vaut une des valeurs : la liste est decoupee en plusieurs requetes.
     * {@code extraWhere} (facultatif) s'ajoute a chaque requete.
     */
    public List<Map<String, String>> queryIn(
            String tables, String fields, String column, Collection<String> values, String extraWhere) {
        List<String> distinct = values.stream().distinct().sorted().toList();
        List<Map<String, String>> rows = new ArrayList<>();
        for (int i = 0; i < distinct.size(); i += IN_CHUNK) {
            String in = column + " IN (" + quoted(distinct.subList(i, Math.min(i + IN_CHUNK, distinct.size()))) + ")";
            rows.addAll(query(tables, fields, extraWhere == null ? in : in + " AND " + extraWhere));
        }
        return rows;
    }

    /** Valeurs entre apostrophes pour un filtre Cargo, apostrophes internes doublees. */
    public static String quoted(Collection<String> values) {
        return values.stream().map(v -> "'" + v.replace("'", "''") + "'").collect(Collectors.joining(","));
    }

    private List<Map<String, String>> fetchPage(String tables, String fields, String where, int offset) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("tables", tables);
        params.put("fields", fields);
        params.put("where", where);
        params.put("format", "json");
        params.put("limit", String.valueOf(PAGE_SIZE));
        params.put("offset", String.valueOf(offset));
        String query = params.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(exportUrl + "?" + query))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofSeconds(90))
                .GET()
                .build();
        for (int attempt = 0; ; attempt++) {
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    throw new IOException("HTTP " + response.statusCode());
                }
                String body = response.body().strip();
                if (!body.startsWith("[")) {
                    // Requete refusee par Cargo (champ inconnu...) ou page d'erreur : pas de JSON.
                    throw new IOException("reponse inattendue : " + body.substring(0, Math.min(body.length(), 200)));
                }
                return parse(body);
            } catch (IOException e) {
                if (attempt >= retryDelaysMs.length) {
                    LOG.error(
                            "Leaguepedia : abandon apres {} essais, tables={}, where={}, offset={} : {}",
                            attempt + 1,
                            tables,
                            where,
                            offset,
                            e.getMessage());
                    throw new LeaguepediaUnavailableException("Leaguepedia ne repond pas (" + e.getMessage() + ")", e);
                }
                LOG.warn(
                        "Leaguepedia : {} (tables={}, where={}, offset={}), essai {} sur {}",
                        e.getMessage(),
                        tables,
                        where,
                        offset,
                        attempt + 1,
                        retryDelaysMs.length + 1);
                pause(retryDelaysMs[attempt]);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                LOG.warn("Leaguepedia : requete interrompue (tables={}, offset={})", tables, offset);
                throw new LeaguepediaUnavailableException("Import interrompu", e);
            }
        }
    }

    /** Champs "DateTime UTC" -> "DateTime_UTC", valeurs en texte (l'export renvoie aussi des nombres). */
    private List<Map<String, String>> parse(String body) throws IOException {
        List<Map<String, Object>> raw = mapper.readValue(body, new TypeReference<>() {});
        List<Map<String, String>> rows = new ArrayList<>(raw.size());
        for (Map<String, Object> r : raw) {
            Map<String, String> row = new HashMap<>();
            r.forEach((k, v) -> row.put(k.replace(' ', '_'), v == null ? "" : String.valueOf(v)));
            rows.add(row);
        }
        return rows;
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LeaguepediaUnavailableException("Import interrompu", e);
        }
    }
}
