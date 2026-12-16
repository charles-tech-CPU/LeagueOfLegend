package com.charles.lolresults.service;

import com.charles.lolresults.domain.CompetitionType;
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
import com.charles.lolresults.leaguepedia.SeasonPlan.TransferPlan;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Import d'une saison depuis Leaguepedia, declenche depuis l'appli : championnats et leur
 * calendrier, equipes (creees si besoin), effectifs (nouveaux joueurs, transferts, departs) et
 * mercato (transferts des equipes des ligues suivies, meme avant la sortie du calendrier).
 * Rejouable a volonte : seul ce qui manque est ajoute, les horaires des matchs pas encore
 * joues suivent Leaguepedia, et rien de ce qui a ete saisi (scores, manches...) n'est ecrase.
 *
 * <p>Les donnees sont d'abord toutes lues sur Leaguepedia, hors transaction, puis ecrites en une
 * fois par {@link LeaguepediaImportWriter}.
 */
@Service
public class LeaguepediaImportService {

    private static final String OVERVIEW_PAGE = "OverviewPage";
    private static final String ALL_NAME = "AllName";
    private static final String LANES = "('Top','Jungle','Mid','Bot','Support')";
    private static final String ROSTER_CHANGE_FIELDS = "Player,Team,Date_Sort,Direction,Roles";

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
                .map(p -> p.get(OVERVIEW_PAGE))
                .toList();
        List<Map<String, String>> matches = pages.isEmpty()
                ? List.of()
                : client.queryIn(
                        "MatchSchedule",
                        "OverviewPage,MatchId,Team1,Team2,BestOf,DateTime_UTC,Tab,Phase,N_MatchInTab,N_TabInPage,IsTiebreaker",
                        OVERVIEW_PAGE,
                        pages,
                        null);
        List<CompetitionPlan> competitions = LeaguepediaPlanner.buildCompetitions(season, drafts, matches);
        Set<String> teamNames = LeaguepediaPlanner.teamNames(competitions);
        Map<String, String> tracked = mercatoTeams(season, tournaments, competitions);
        if (teamNames.isEmpty() && tracked.isEmpty()) {
            return new SeasonPlan(season, competitions, Map.of(), List.of(), List.of(), List.of());
        }
        return rosters(season, competitions, teams(teamNames), pages, tracked);
    }

    /**
     * Equipes suivies par le mercato (nom Leaguepedia -> code de ligue) : celles des ligues
     * regionales de la saison precedente, puis celles de la saison (qui l'emportent : promotion,
     * changement de ligue). Le mercato se joue surtout avant la sortie des calendriers : sans la
     * saison precedente, il serait vide pour la plupart des ligues.
     */
    private Map<String, String> mercatoTeams(
            int season, List<Map<String, String>> tournaments, List<CompetitionPlan> competitions) {
        Map<String, String> previousPages =
                LeaguepediaPlanner.regionalPages(LeaguepediaPlanner.selectCompetitions(season - 1, tournaments));
        Map<String, String> teams = new TreeMap<>();
        if (!previousPages.isEmpty()) {
            for (Map<String, String> m : client.queryIn(
                    "MatchSchedule", "OverviewPage,Team1,Team2", OVERVIEW_PAGE, previousPages.keySet(), null)) {
                String league = previousPages.get(m.get(OVERVIEW_PAGE));
                for (String team : new String[] {m.get("Team1"), m.get("Team2")}) {
                    if (league != null && team != null && !team.isBlank() && !"TBD".equalsIgnoreCase(team.trim())) {
                        teams.put(team.trim(), league);
                    }
                }
            }
        }
        teams.putAll(LeaguepediaPlanner.leagueTeams(competitions));
        return teams;
    }

    private Map<String, TeamInfo> teams(Set<String> names) {
        Map<String, Map<String, String>> pages = new HashMap<>();
        for (Map<String, String> r : client.queryIn("Teams", "OverviewPage,Short,Region", OVERVIEW_PAGE, names, null)) {
            pages.put(r.get(OVERVIEW_PAGE), r);
        }
        Map<String, Set<String>> aliases = new HashMap<>();
        for (Map<String, String> r :
                client.queryIn("TeamRedirects", "AllName,_pageName=Target", "_pageName", names, null)) {
            aliases.computeIfAbsent(r.get("Target"), k -> new LinkedHashSet<>()).add(r.get(ALL_NAME));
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
            int season,
            List<CompetitionPlan> competitions,
            Map<String, TeamInfo> teams,
            List<String> pages,
            Map<String, String> tracked) {
        Set<String> teamNames = teams.keySet();
        List<Map<String, String>> registered = pages.isEmpty()
                ? List.of()
                : client.queryIn("TournamentPlayers", "OverviewPage,Team,Link,Role", OVERVIEW_PAGE, pages, null);
        List<Map<String, String>> players = client.queryIn(
                "Players",
                "OverviewPage,ID,Team,Role,NationalityPrimary,Country",
                "Team",
                teamNames,
                "Role IN " + LANES);
        // Mouvements des equipes de la saison et de celles que suit le mercato, depuis l'intersaison.
        LocalDate mercatoStart = LocalDate.of(season - 1, 10, 1);
        LocalDate mercatoEnd = LocalDate.of(season, 9, 30);
        Set<String> changeTeams = new TreeSet<>(teamNames);
        changeTeams.addAll(tracked.keySet());
        List<Map<String, String>> changes = changeTeams.isEmpty()
                ? List.of()
                : client.queryIn(
                        "RosterChanges",
                        ROSTER_CHANGE_FIELDS,
                        "Team",
                        changeTeams,
                        "Date_Sort >= '" + mercatoStart + "'");
        // L'autre equipe d'un transfert est souvent hors des ligues suivies (academie, 2e division...) :
        // tous les mouvements des joueurs concernes, pour la retrouver.
        Set<String> movers = new TreeSet<>();
        changes.forEach(r -> movers.add(r.get("Player")));
        movers.removeIf(l -> l == null || l.isBlank());
        List<Map<String, String>> moverChanges = tracked.isEmpty() || movers.isEmpty()
                ? List.of()
                : client.queryIn(
                        "RosterChanges",
                        ROSTER_CHANGE_FIELDS,
                        "Player",
                        movers,
                        "Date_Sort >= '" + mercatoStart + "' AND Date_Sort <= '" + mercatoEnd + "'");

        // Liens (pseudos, anciennes pages) -> page actuelle du joueur.
        Set<String> links = new TreeSet<>();
        registered.forEach(r -> links.add(r.get("Link")));
        changes.forEach(r -> links.add(r.get("Player")));
        moverChanges.forEach(r -> links.add(r.get("Player")));
        links.removeIf(l -> l == null || l.isBlank());
        Map<String, String> exact = new HashMap<>();
        Map<String, Set<String>> folded = new HashMap<>();
        if (!links.isEmpty()) {
            for (Map<String, String> r :
                    client.queryIn("PlayerRedirects", "AllName,OverviewPage", ALL_NAME, links, null)) {
                exact.put(r.get(ALL_NAME), r.get(OVERVIEW_PAGE));
                folded.computeIfAbsent(r.get(ALL_NAME).toLowerCase(Locale.ROOT), k -> new HashSet<>())
                        .add(r.get(OVERVIEW_PAGE));
            }
        }
        UnaryOperator<String> pageOf = link -> {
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
        players.forEach(p -> info.put(p.get(OVERVIEW_PAGE), p));
        Set<String> unknown = new TreeSet<>(involved);
        unknown.removeAll(info.keySet());
        if (!unknown.isEmpty()) {
            client.queryIn("Players", "OverviewPage,ID,NationalityPrimary,Country", OVERVIEW_PAGE, unknown, null)
                    .forEach(p -> info.put(p.get(OVERVIEW_PAGE), p));
        }
        Map<String, Set<String>> names = new HashMap<>();
        if (!involved.isEmpty()) {
            for (Map<String, String> r :
                    client.queryIn("PlayerRedirects", "AllName,OverviewPage", OVERVIEW_PAGE, involved, null)) {
                names.computeIfAbsent(r.get(OVERVIEW_PAGE), k -> new LinkedHashSet<>())
                        .add(r.get(ALL_NAME));
            }
        }
        Function<String, PlayerInfo> player = page -> {
            Map<String, String> p = info.getOrDefault(page, Map.of());
            String pseudo = blankToNull(p.get("ID"));
            if (pseudo == null) {
                // "Kevin (Lee Sang-jun)" -> "Kevin"
                int paren = page.indexOf(" (");
                pseudo = (paren > 0 ? page.substring(0, paren) : page).trim();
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

        List<Map<String, String>> allChanges = new ArrayList<>(changes);
        allChanges.addAll(moverChanges);
        List<TransferPlan> transfers = transferPlans(
                LeaguepediaPlanner.transfers(mercatoStart, mercatoEnd, tracked.keySet(), allChanges, pageOf),
                tracked,
                competitions,
                player);
        return new SeasonPlan(season, competitions, teams, entries, departures, transfers);
    }

    /**
     * Ligue et competition de chaque transfert : celles de l'equipe rejointe si elle est suivie,
     * sinon de l'equipe quittee. La competition est celle de la saison ou joue cette equipe
     * (la premiere en date), nulle tant que son calendrier n'est pas publie.
     */
    private static List<TransferPlan> transferPlans(
            List<LeaguepediaPlanner.Move> moves,
            Map<String, String> tracked,
            List<CompetitionPlan> competitions,
            Function<String, PlayerInfo> player) {
        Map<String, String> competitionOf = new HashMap<>();
        competitions.stream()
                .filter(c -> c.type() == CompetitionType.REGIONAL_LEAGUE)
                .sorted(Comparator.comparing(CompetitionPlan::start, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(c -> LeaguepediaPlanner.teamNames(List.of(c))
                        .forEach(t -> competitionOf.putIfAbsent(t, c.sourceKey())));
        Map<String, TransferPlan> plans = new LinkedHashMap<>();
        for (LeaguepediaPlanner.Move m : moves) {
            String side = m.toTeam() != null && tracked.containsKey(m.toTeam()) ? m.toTeam() : m.fromTeam();
            String key = LeaguepediaPlanner.SOURCE_PREFIX + "transfer:" + m.page() + "|"
                    + Objects.toString(m.fromTeam(), "") + "|" + Objects.toString(m.toTeam(), "") + "|" + m.date();
            plans.putIfAbsent(
                    key,
                    new TransferPlan(
                            key,
                            m.page(),
                            player.apply(m.page()).pseudo(),
                            m.position(),
                            m.fromTeam(),
                            m.toTeam(),
                            m.date(),
                            tracked.get(side),
                            competitionOf.get(side)));
        }
        return new ArrayList<>(plans.values());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
