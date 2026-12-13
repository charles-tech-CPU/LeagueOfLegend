package com.charles.lolresults.service;

import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.LeaguepediaClient;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner.Draft;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner.Rosters;
import com.charles.lolresults.leaguepedia.SeasonPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.CompetitionPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.Departure;
import com.charles.lolresults.leaguepedia.SeasonPlan.PlayerInfo;
import com.charles.lolresults.leaguepedia.SeasonPlan.RosterEntry;
import com.charles.lolresults.leaguepedia.SeasonPlan.TeamInfo;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Import d'une saison depuis Leaguepedia, declenche depuis l'appli : championnats et leur
 * calendrier, equipes (creees si besoin) et effectifs (nouveaux joueurs, transferts, departs).
 * Rejouable a volonte : seul ce qui manque est ajoute, les horaires des matchs pas encore
 * joues suivent Leaguepedia, et rien de ce qui a ete saisi (scores, manches...) n'est ecrase.
 *
 * <p>Les donnees sont d'abord toutes lues sur Leaguepedia, hors transaction, puis ecrites en une
 * fois par {@link LeaguepediaImportWriter}.
 */
@Service
public class LeaguepediaImportService {

    private static final String LANES = "('Top','Jungle','Mid','Bot','Support')";

    private final LeaguepediaClient client;
    private final LeaguepediaImportWriter writer;
    private final Clock clock;
    /** Un seul import a la fois (les requetes Leaguepedia sont lentes et limitees). */
    private final AtomicBoolean running = new AtomicBoolean();

    @Autowired
    public LeaguepediaImportService(LeaguepediaClient client, LeaguepediaImportWriter writer) {
        this(client, writer, Clock.systemDefaultZone());
    }

    LeaguepediaImportService(LeaguepediaClient client, LeaguepediaImportWriter writer, Clock clock) {
        this.client = client;
        this.writer = writer;
        this.clock = clock;
    }

    public LeaguepediaImportDto importSeason(int season) {
        int maxSeason = LocalDate.now(clock).getYear() + 1;
        if (season < 2011 || season > maxSeason) {
            throw new IllegalArgumentException("Saison a importer entre 2011 et " + maxSeason);
        }
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Un import Leaguepedia est deja en cours");
        }
        try {
            return writer.apply(plan(season), LocalDate.now(clock));
        } finally {
            running.set(false);
        }
    }

    /** Lit tout ce qu'il faut sur Leaguepedia et le met en forme, sans toucher a la base. */
    SeasonPlan plan(int season) {
        List<Map<String, String>> tournaments = client.query(
                "Tournaments",
                "Name,OverviewPage,DateStart,Date,League,Region,Split,Year,IsQualifier,IsPlayoffs,IsOfficial",
                "Year>=" + (season - 1) + " AND Year<=" + season + " AND TournamentLevel='Primary'");
        List<Draft> drafts = LeaguepediaPlanner.selectCompetitions(season, tournaments);
        List<String> pages = drafts.stream()
                .flatMap(d -> d.pages().stream())
                .map(p -> p.get("OverviewPage"))
                .toList();
        List<Map<String, String>> matches = pages.isEmpty()
                ? List.of()
                : client.queryIn(
                        "MatchSchedule",
                        "OverviewPage,MatchId,Team1,Team2,BestOf,DateTime_UTC,Tab,Phase,N_MatchInTab,N_TabInPage,IsTiebreaker",
                        "OverviewPage",
                        pages,
                        null);
        List<CompetitionPlan> competitions = LeaguepediaPlanner.buildCompetitions(season, drafts, matches);
        Set<String> teamNames = LeaguepediaPlanner.teamNames(competitions);
        if (teamNames.isEmpty()) {
            return new SeasonPlan(season, competitions, Map.of(), List.of(), List.of());
        }
        return rosters(season, competitions, teams(teamNames), pages);
    }

    private Map<String, TeamInfo> teams(Set<String> names) {
        Map<String, Map<String, String>> pages = new HashMap<>();
        for (Map<String, String> r :
                client.queryIn("Teams", "OverviewPage,Short,Region", "OverviewPage", names, null)) {
            pages.put(r.get("OverviewPage"), r);
        }
        Map<String, Set<String>> aliases = new HashMap<>();
        for (Map<String, String> r :
                client.queryIn("TeamRedirects", "AllName,_pageName=Target", "_pageName", names, null)) {
            aliases.computeIfAbsent(r.get("Target"), k -> new LinkedHashSet<>()).add(r.get("AllName"));
        }
        Map<String, TeamInfo> teams = new HashMap<>();
        for (String name : names) {
            Map<String, String> page = pages.getOrDefault(name, Map.of());
            Set<String> others = aliases.getOrDefault(name, new LinkedHashSet<>());
            others.remove(name);
            teams.put(
                    name, new TeamInfo(name, blankToNull(page.get("Short")), blankToNull(page.get("Region")), others));
        }
        return teams;
    }

    private SeasonPlan rosters(
            int season, List<CompetitionPlan> competitions, Map<String, TeamInfo> teams, List<String> pages) {
        Set<String> teamNames = teams.keySet();
        List<Map<String, String>> registered =
                client.queryIn("TournamentPlayers", "OverviewPage,Team,Link,Role", "OverviewPage", pages, null);
        List<Map<String, String>> players = client.queryIn(
                "Players",
                "OverviewPage,ID,Team,Role,NationalityPrimary,Country",
                "Team",
                teamNames,
                "Role IN " + LANES);
        List<Map<String, String>> changes = client.queryIn(
                "RosterChanges",
                "Player,Team,Date_Sort,Direction,Roles",
                "Team",
                teamNames,
                "Date_Sort >= '" + (season - 1) + "-10-01'");

        // Liens (pseudos, anciennes pages) -> page actuelle du joueur.
        Set<String> links = new TreeSet<>();
        registered.forEach(r -> links.add(r.get("Link")));
        changes.forEach(r -> links.add(r.get("Player")));
        links.removeIf(l -> l == null || l.isBlank());
        Map<String, String> exact = new HashMap<>();
        Map<String, Set<String>> folded = new HashMap<>();
        if (!links.isEmpty()) {
            for (Map<String, String> r :
                    client.queryIn("PlayerRedirects", "AllName,OverviewPage", "AllName", links, null)) {
                exact.put(r.get("AllName"), r.get("OverviewPage"));
                folded.computeIfAbsent(r.get("AllName").toLowerCase(Locale.ROOT), k -> new HashSet<>())
                        .add(r.get("OverviewPage"));
            }
        }
        Function<String, String> pageOf = link -> {
            if (exact.containsKey(link)) {
                return exact.get(link);
            }
            Set<String> candidates = folded.getOrDefault(link.toLowerCase(Locale.ROOT), Set.of());
            return candidates.size() == 1 ? candidates.iterator().next() : link;
        };
        Rosters rosters = LeaguepediaPlanner.rosters(teamNames, registered, players, changes, pageOf);

        Set<String> involved = new TreeSet<>();
        rosters.slots().forEach(s -> involved.add(s.page()));
        rosters.leaves().forEach(l -> involved.add(l.page()));
        Map<String, Map<String, String>> info = new HashMap<>();
        players.forEach(p -> info.put(p.get("OverviewPage"), p));
        Set<String> unknown = new TreeSet<>(involved);
        unknown.removeAll(info.keySet());
        if (!unknown.isEmpty()) {
            client.queryIn("Players", "OverviewPage,ID,NationalityPrimary,Country", "OverviewPage", unknown, null)
                    .forEach(p -> info.put(p.get("OverviewPage"), p));
        }
        Map<String, Set<String>> names = new HashMap<>();
        if (!involved.isEmpty()) {
            for (Map<String, String> r :
                    client.queryIn("PlayerRedirects", "AllName,OverviewPage", "OverviewPage", involved, null)) {
                names.computeIfAbsent(r.get("OverviewPage"), k -> new LinkedHashSet<>())
                        .add(r.get("AllName"));
            }
        }
        Function<String, PlayerInfo> player = page -> {
            Map<String, String> p = info.getOrDefault(page, Map.of());
            String pseudo = blankToNull(p.get("ID"));
            if (pseudo == null) {
                pseudo = page.replaceAll("\\s*\\(.*\\)$", "").trim();
            }
            String country = blankToNull(p.get("NationalityPrimary"));
            Set<String> all = new LinkedHashSet<>(names.getOrDefault(page, Set.of()));
            all.add(page);
            all.add(pseudo);
            return new PlayerInfo(
                    page,
                    LeaguepediaPlanner.truncate(pseudo, 50),
                    LeaguepediaPlanner.countryCode(country != null ? country : p.get("Country")),
                    all);
        };
        List<RosterEntry> entries = rosters.slots().stream()
                .map(s -> new RosterEntry(player.apply(s.page()), s.team(), s.position(), s.joinDate()))
                .toList();
        List<Departure> departures = rosters.leaves().stream()
                .map(l -> new Departure(player.apply(l.page()), l.team(), l.date()))
                .toList();
        return new SeasonPlan(season, competitions, teams, entries, departures);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
