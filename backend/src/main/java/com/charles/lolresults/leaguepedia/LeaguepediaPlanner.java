package com.charles.lolresults.leaguepedia;

import com.charles.lolresults.domain.BestOf;
import com.charles.lolresults.domain.CompetitionSplit;
import com.charles.lolresults.domain.CompetitionType;
import com.charles.lolresults.domain.MatchPhase;
import com.charles.lolresults.domain.Position;
import com.charles.lolresults.domain.StageFormat;
import com.charles.lolresults.leaguepedia.SeasonPlan.CompetitionPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.MatchPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.StagePlan;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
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
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Transforme les tables Leaguepedia d'une saison (tournois, calendrier, effectifs) en
 * {@link SeasonPlan}, sans acces a la base : meme regles que import/import_leaguepedia.py
 * (ligues majeures et evenements officiels, ni qualifications ni promotions).
 */
public final class LeaguepediaPlanner {

    public static final String SOURCE_PREFIX = "leaguepedia:";

    /** Ligues retenues (1re division de chaque region, evenements officiels) et leur code dans l'appli. */
    static final Map<String, String> LEAGUE_CODES = Map.ofEntries(
            Map.entry("World Championship", "WORLDS"),
            Map.entry("Mid-Season Invitational", "MSI"),
            Map.entry("First Stand", "FST"),
            Map.entry("LoL Champions Korea", "LCK"),
            Map.entry("Tencent LoL Pro League", "LPL"),
            Map.entry("League of Legends Championship Series", "LCS"),
            Map.entry("LoL EMEA Championship", "LEC"),
            Map.entry("League of Legends European Championship", "LEC"),
            Map.entry("League of Legends Championship Pacific", "LCP"),
            Map.entry("Pacific Championship Series", "PCS"),
            Map.entry("Vietnam Championship Series", "VCS"),
            Map.entry("Circuit Brazilian League of Legends", "CBLOL"),
            Map.entry("Campeonato Brasileiro de League of Legends", "CBLOL"),
            Map.entry("League of Legends Championship of The Americas", "LTA"),
            Map.entry("League of Legends Championship of The Americas North", "LTA N"),
            Map.entry("League of Legends Championship of The Americas South", "LTA S"),
            Map.entry("Turkish Championship League", "TCL"),
            Map.entry("LoL Japan League", "LJL"),
            Map.entry("Liga Latinoamerica", "LLA"),
            Map.entry("League of Legends Circuit Oceania", "LCO"));

    static final String TBD = "TBD";
    static final String IS_PLAYOFFS = "IsPlayoffs";
    static final String LEAGUE = "League";
    static final String OVERVIEW_PAGE = "OverviewPage";
    static final String TEAM1 = "Team1";
    static final String TEAM2 = "Team2";
    static final String DATE_SORT = "Date_Sort";
    static final String DIRECTION = "Direction";

    private static final Pattern EXCLUDED_NAME =
            Pattern.compile("qualifier|promotion|relegation", Pattern.CASE_INSENSITIVE);
    private static final Pattern KO_TAB = Pattern.compile(
            "final|semi|quarter|round of \\d|\\bro\\d|playoff|bracket|knockout|elimination|upper|lower|"
                    + "third|3rd|decider|gauntlet|qualification match|grand",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TIEBREAK_TAB = Pattern.compile("tie-?break", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAY_IN = Pattern.compile("play-?in", Pattern.CASE_INSENSITIVE);
    private static final Pattern THIRD_PLACE_TAB =
            Pattern.compile("third|3rd|fifth|5th|place match", Pattern.CASE_INSENSITIVE);
    private static final Pattern SWISS = Pattern.compile("swiss", Pattern.CASE_INSENSITIVE);
    private static final Pattern FINAL_TAB = Pattern.compile("^(grand )?finals?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOWER_TAB = Pattern.compile("lower|loser", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR_IN_NAME = Pattern.compile("\\b(20\\d\\d)\\b");
    private static final Pattern SPLIT_NUMBER = Pattern.compile("\\b(?:Split|Season) (\\d)\\b");
    private static final Pattern GROUP_TAB = Pattern.compile("^(week|day|round) (\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAYOFFS_SUFFIX = Pattern.compile("\\s+Playoffs$");
    private static final Pattern LANE =
            Pattern.compile("\\b(top|jungle|mid|bot|ad carry|adc|support)\\b", Pattern.CASE_INSENSITIVE);

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    private static final List<Map.Entry<Pattern, String>> KO_LABELS = List.of(
            Map.entry(Pattern.compile("^(grand )?finals?$", Pattern.CASE_INSENSITIVE), "Finale"),
            Map.entry(Pattern.compile("semi", Pattern.CASE_INSENSITIVE), "Demi-finale"),
            Map.entry(Pattern.compile("quarter", Pattern.CASE_INSENSITIVE), "Quart de finale"),
            Map.entry(Pattern.compile("round of 16|ro16", Pattern.CASE_INSENSITIVE), "Huitieme de finale"),
            Map.entry(Pattern.compile("third|3rd", Pattern.CASE_INSENSITIVE), "Petite finale"),
            Map.entry(Pattern.compile("fifth|5th", Pattern.CASE_INSENSITIVE), "Match pour la 5e place"));

    private LeaguepediaPlanner() {}

    // ---------------------------------------------------------------------------------------
    // Selection des tournois et regroupement en competitions
    // ---------------------------------------------------------------------------------------

    /** Pages Leaguepedia d'une competition (saison reguliere puis playoffs...), dans l'ordre. */
    public record Draft(List<Map<String, String>> pages, CompetitionSplit split) {

        public Map<String, String> mainPage() {
            return pages.stream()
                    .filter(p -> !"1".equals(p.get(IS_PLAYOFFS)))
                    .findFirst()
                    .orElse(pages.get(0));
        }
    }

    /** Tournois officiels de la saison retenus, regroupes par split de ligue (saison reguliere + playoffs). */
    public static List<Draft> selectCompetitions(int season, List<Map<String, String>> tournaments) {
        List<Map<String, String>> selected = tournaments.stream()
                .filter(t -> seasonOf(t) == season && isSelected(t))
                .sorted(Comparator.comparing((Map<String, String> t) -> orLast(v(t, "DateStart")))
                        .thenComparing(t -> v(t, "Name")))
                .toList();
        Map<String, List<Map<String, String>>> byKey = new LinkedHashMap<>();
        Map<String, CompetitionSplit> splits = new HashMap<>();
        Map<String, String> lastWithoutSplit = new HashMap<>();
        for (Map<String, String> t : selected) {
            CompetitionSplit split = explicitSplit(t);
            String league = v(t, LEAGUE);
            String key;
            if (split != null) {
                key = league + "|" + split;
            } else if ("1".equals(t.get(IS_PLAYOFFS)) && lastWithoutSplit.containsKey(league)) {
                key = lastWithoutSplit.get(league);
            } else {
                key = "page|" + v(t, OVERVIEW_PAGE);
                lastWithoutSplit.put(league, key);
            }
            byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(t);
            splits.putIfAbsent(key, split);
        }
        return byKey.entrySet().stream()
                .map(e -> new Draft(e.getValue(), splits.get(e.getKey())))
                .toList();
    }

    static boolean isSelected(Map<String, String> t) {
        return "1".equals(t.get("IsOfficial"))
                && !"1".equals(t.get("IsQualifier"))
                && !EXCLUDED_NAME.matcher(v(t, "Name")).find()
                && LEAGUE_CODES.containsKey(v(t, LEAGUE));
    }

    /** Saison : l'annee du nom si elle y figure, sinon celle de Leaguepedia. */
    static int seasonOf(Map<String, String> t) {
        Matcher m = YEAR_IN_NAME.matcher(v(t, "Name"));
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        String year = v(t, "Year");
        return year.matches("\\d+") ? Integer.parseInt(year) : 0;
    }

    /** Split ecrit dans le nom (Winter/Spring/Summer, Split 1/2/3, Opening/Closing), sinon nul. */
    static CompetitionSplit explicitSplit(Map<String, String> t) {
        String name = v(t, "Name");
        String splitField = v(t, "Split");
        for (CompetitionSplit s : CompetitionSplit.values()) {
            String word = s.name().charAt(0) + s.name().substring(1).toLowerCase(Locale.ROOT);
            if (splitField.contains(word)
                    || Pattern.compile("\\b" + word + "\\b").matcher(name).find()) {
                return s;
            }
        }
        Matcher number = SPLIT_NUMBER.matcher(name);
        if (number.find()) {
            return switch (number.group(1)) {
                case "1" -> CompetitionSplit.WINTER;
                case "2" -> CompetitionSplit.SPRING;
                default -> CompetitionSplit.SUMMER;
            };
        }
        if (name.matches(".*\\bOpening\\b.*")) {
            return CompetitionSplit.SPRING;
        }
        return name.matches(".*\\bClosing\\b.*") ? CompetitionSplit.SUMMER : null;
    }

    static CompetitionSplit monthSplit(LocalDate date) {
        if (date == null) {
            return null;
        }
        int month = date.getMonthValue();
        if (month >= 11 || month <= 2) {
            return CompetitionSplit.WINTER;
        }
        return month <= 5 ? CompetitionSplit.SPRING : CompetitionSplit.SUMMER;
    }

    // ---------------------------------------------------------------------------------------
    // Phases et matchs
    // ---------------------------------------------------------------------------------------

    /** Competitions avec au moins un match publie (les autres seront importees quand leur calendrier sortira). */
    public static List<CompetitionPlan> buildCompetitions(
            int season, List<Draft> drafts, List<Map<String, String>> matchRows) {
        Map<String, List<Map<String, String>>> byPage = new HashMap<>();
        for (Map<String, String> m : matchRows) {
            byPage.computeIfAbsent(v(m, OVERVIEW_PAGE), k -> new ArrayList<>()).add(m);
        }
        List<CompetitionPlan> plans = new ArrayList<>();
        for (Draft draft : drafts) {
            CompetitionPlan plan = buildCompetition(season, draft, byPage);
            if (!plan.stages().isEmpty()) {
                plans.add(plan);
            }
        }
        return plans;
    }

    /** Une phase en construction : ses matchs Leaguepedia, regroupes par nature. */
    private static final class StageRows {
        final String name;
        final boolean knockout;
        final boolean playIn;
        final List<Map<String, String>> rows = new ArrayList<>();
        final List<Map<String, String>> tiebreaks = new ArrayList<>();

        StageRows(String name, boolean knockout, boolean playIn) {
            this.name = name;
            this.knockout = knockout;
            this.playIn = playIn;
        }
    }

    static CompetitionPlan buildCompetition(int season, Draft draft, Map<String, List<Map<String, String>>> byPage) {
        Map<String, String> main = draft.mainPage();
        boolean event = isEvent(main);
        List<LocalDate> dates = new ArrayList<>();
        for (Map<String, String> page : draft.pages()) {
            parseDate(v(page, "DateStart")).ifPresent(dates::add);
            parseDate(v(page, "Date")).ifPresent(dates::add);
        }
        Map<String, StageRows> stages = new LinkedHashMap<>();
        for (Map<String, String> page : draft.pages()) {
            List<Map<String, String>> rows = new ArrayList<>(byPage.getOrDefault(v(page, OVERVIEW_PAGE), List.of()));
            rows.sort(MATCH_ORDER);
            for (Map<String, String> m : rows) {
                addToStage(stages, page, m, draft.split() != null || !event);
                kickoff(m).ifPresent(k -> dates.add(k.toLocalDate()));
            }
        }
        LocalDate start = dates.stream().min(Comparator.naturalOrder()).orElse(null);
        LocalDate end = dates.stream().max(Comparator.naturalOrder()).orElse(null);
        LocalDate fallback = start != null ? start : LocalDate.of(season, 1, 1);

        List<StagePlan> stagePlans = new ArrayList<>();
        List<StageRows> all = new ArrayList<>(stages.values());
        StageRows lastMainBracket = all.stream()
                .filter(s -> s.knockout && !s.playIn)
                .reduce((a, b) -> b)
                .orElse(null);
        for (StageRows s : all) {
            if (!s.knockout && s.rows.isEmpty()) {
                // Que des departages : ils rejoignent la phase a elimination.
                continue;
            }
            stagePlans.add(s.knockout ? bracketStage(s, s == lastMainBracket, fallback) : groupStage(s, fallback));
        }

        CompetitionSplit split =
                event ? null : Optional.ofNullable(draft.split()).orElse(monthSplit(start));
        String region = v(main, "Region");
        return new CompetitionPlan(
                SOURCE_PREFIX + v(main, OVERVIEW_PAGE),
                LEAGUE_CODES.getOrDefault(v(main, LEAGUE), v(main, LEAGUE)),
                truncate(PLAYOFFS_SUFFIX.matcher(v(main, "Name")).replaceAll("").trim(), 150),
                event ? CompetitionType.INTERNATIONAL_EVENT : CompetitionType.REGIONAL_LEAGUE,
                region.isEmpty() || "International".equals(region) ? null : region,
                season,
                split,
                start,
                end,
                stagePlans);
    }

    private static boolean isEvent(Map<String, String> t) {
        String region = v(t, "Region");
        return "International".equals(region) || "Wildcard".equals(region) || region.isEmpty();
    }

    private static void addToStage(
            Map<String, StageRows> stages, Map<String, String> page, Map<String, String> m, boolean league) {
        String tab = v(m, "Tab");
        String overview = v(page, OVERVIEW_PAGE);
        boolean playIn =
                PLAY_IN.matcher(tab).find() || PLAY_IN.matcher(overview).find();
        String prefix = playIn ? "Play-In : " : "";
        boolean tbd = isTbd(v(m, TEAM1)) || isTbd(v(m, TEAM2));
        boolean tiebreak =
                "1".equals(m.get("IsTiebreaker")) || TIEBREAK_TAB.matcher(tab).find();
        boolean knockout = "1".equals(page.get(IS_PLAYOFFS))
                || KO_TAB.matcher(tab).find()
                || v(m, "Phase").toLowerCase(Locale.ROOT).contains("playoff");
        if (knockout && !tiebreak) {
            String name = prefix + (league ? "Playoffs" : "Phase finale");
            stages.computeIfAbsent(name, n -> new StageRows(n, true, playIn))
                    .rows
                    .add(m);
            return;
        }
        if (tbd) {
            return; // poule dont l'affiche n'est pas encore connue : importee plus tard
        }
        String lastPart = overview.substring(overview.lastIndexOf('/') + 1);
        String name;
        if (SWISS.matcher(tab).find() || SWISS.matcher(overview).find()) {
            name = "Phase suisse";
        } else if (lastPart.toLowerCase(Locale.ROOT).contains("placement")) {
            name = "Placements";
        } else {
            name = league && !playIn && !lastPart.toLowerCase(Locale.ROOT).contains("group")
                    ? "Saison reguliere"
                    : "Phase de groupes";
        }
        StageRows stage = stages.computeIfAbsent(prefix + name, n -> new StageRows(n, false, playIn));
        (tiebreak ? stage.tiebreaks : stage.rows).add(m);
    }

    private static StagePlan groupStage(StageRows s, LocalDate fallback) {
        List<List<Map<String, String>>> components = components(s.rows);
        boolean pools = components.size() > 1
                && components.stream().allMatch(c -> teamsOf(c).size() >= 3);
        boolean swiss = s.name.endsWith("Phase suisse");
        List<List<Map<String, String>>> pooled = pools ? components : List.of(s.rows);
        StageFormat format = swiss ? StageFormat.SWISS : roundRobinFormat(pooled);
        List<String> groups = new ArrayList<>();
        List<MatchPlan> matches = new ArrayList<>();
        String groupPrefix = s.playIn ? "Play-In " : "";
        for (int g = 0; g < components.size(); g++) {
            String group = pools ? groupPrefix + "Groupe " + (char) ('A' + g) : null;
            if (group != null) {
                groups.add(group);
            }
            for (Map<String, String> m : components.get(g)) {
                matches.add(match(
                        m,
                        fallback,
                        groupLabel(v(m, "Tab")),
                        swiss ? MatchPhase.PLAYOFFS : MatchPhase.REGULAR_SEASON,
                        swiss ? "SWISS_STAGE" : null,
                        group));
            }
        }
        for (Map<String, String> m : s.tiebreaks) {
            matches.add(match(m, fallback, "Departage", MatchPhase.PLAYOFFS, "TIEBREAKER", null));
        }
        matches.sort(Comparator.comparing(MatchPlan::date)
                .thenComparing(MatchPlan::time, Comparator.nullsLast(Comparator.naturalOrder())));
        Set<String> teams = teamsOf(s.rows);
        return new StagePlan(s.name, format, majorityBestOf(s.rows), teams.size(), groups, matches);
    }

    private static StagePlan bracketStage(StageRows s, boolean decidesTitle, LocalDate fallback) {
        List<Map<String, String>> rows = new ArrayList<>(s.rows);
        rows.addAll(s.tiebreaks);
        rows.sort(MATCH_ORDER);
        boolean doubleElimination =
                rows.stream().anyMatch(m -> LOWER_TAB.matcher(v(m, "Tab")).find());
        Map<String, Integer> totals = new HashMap<>();
        for (Map<String, String> m : rows) {
            totals.merge(koLabel(v(m, "Tab")), 1, Integer::sum);
        }
        Map<String, Integer> seen = new HashMap<>();
        List<MatchPlan> matches = new ArrayList<>();
        for (Map<String, String> m : rows) {
            String tab = v(m, "Tab");
            String label = koLabel(tab);
            int n = seen.merge(label, 1, Integer::sum);
            String round = totals.get(label) > 1 ? label + " " + n : label;
            matches.add(match(
                    m,
                    fallback,
                    round,
                    MatchPhase.PLAYOFFS,
                    bracketSide(tab, s.playIn, decidesTitle, doubleElimination),
                    null));
        }
        return new StagePlan(
                s.name,
                doubleElimination ? StageFormat.DOUBLE_ELIMINATION : StageFormat.SINGLE_ELIMINATION,
                majorityBestOf(rows),
                teamsOf(rows).size(),
                List.of(),
                matches);
    }

    static String bracketSide(String tab, boolean playIn, boolean decidesTitle, boolean doubleElimination) {
        if (THIRD_PLACE_TAB.matcher(tab).find()) {
            return "PLACEMENT";
        }
        if (playIn) {
            return "PLAY_IN";
        }
        if (FINAL_TAB.matcher(tab.trim()).matches()) {
            return decidesTitle ? "GRAND_FINAL" : "BRACKET";
        }
        if (!doubleElimination) {
            return "BRACKET";
        }
        return LOWER_TAB.matcher(tab).find() ? "LOWER" : "UPPER";
    }

    private static MatchPlan match(
            Map<String, String> m, LocalDate fallback, String round, MatchPhase phase, String side, String group) {
        Optional<LocalDateTime> kickoff = kickoff(m);
        String key = v(m, "MatchId").isBlank()
                ? v(m, OVERVIEW_PAGE) + "#" + v(m, "Tab") + "#" + v(m, "N_MatchInTab")
                : v(m, "MatchId");
        return new MatchPlan(
                truncate(SOURCE_PREFIX + key, 255),
                teamOrNull(v(m, TEAM1)),
                teamOrNull(v(m, TEAM2)),
                kickoff.map(LocalDateTime::toLocalDate).orElse(fallback),
                kickoff.map(LocalDateTime::toLocalTime).orElse(null),
                bestOf(v(m, "BestOf")),
                truncate(round, 50),
                phase,
                side,
                group);
    }

    private static final Comparator<Map<String, String>> MATCH_ORDER = Comparator.comparing(
                    (Map<String, String> m) -> orLast(v(m, "DateTime_UTC")))
            .thenComparingInt(m -> toInt(v(m, "N_TabInPage")))
            .thenComparingInt(m -> toInt(v(m, "N_MatchInTab")));

    /** Poules = composantes connexes du graphe "qui joue contre qui", dans l'ordre de leur premier match. */
    static List<List<Map<String, String>>> components(List<Map<String, String>> rows) {
        Map<String, String> parent = new HashMap<>();
        UnaryOperator<String> find = x -> root(parent, x);
        for (Map<String, String> m : rows) {
            parent.put(find.apply(v(m, TEAM1)), find.apply(v(m, TEAM2)));
        }
        Map<String, List<Map<String, String>>> groups = new LinkedHashMap<>();
        for (Map<String, String> m : rows) {
            groups.computeIfAbsent(find.apply(v(m, TEAM1)), k -> new ArrayList<>())
                    .add(m);
        }
        return new ArrayList<>(groups.values());
    }

    /** Racine de x dans l'union-find (avec compression du chemin). */
    private static String root(Map<String, String> parent, String x) {
        parent.putIfAbsent(x, x);
        String root = x;
        while (!parent.get(root).equals(root)) {
            root = parent.get(root);
        }
        parent.put(x, root);
        return root;
    }

    /** Toutes les rencontres jouees une fois (ou deux) : poule simple (ou aller-retour) ; sinon OTHER. */
    static StageFormat roundRobinFormat(List<List<Map<String, String>>> pools) {
        Set<StageFormat> formats = new HashSet<>();
        for (List<Map<String, String>> pool : pools) {
            int n = teamsOf(pool).size();
            Map<String, Integer> pairs = new HashMap<>();
            for (Map<String, String> m : pool) {
                String a = v(m, TEAM1);
                String b = v(m, TEAM2);
                pairs.merge(a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a, 1, Integer::sum);
            }
            int max = pairs.values().stream().max(Integer::compare).orElse(0);
            if (pairs.size() != n * (n - 1) / 2 || max > 2) {
                formats.add(StageFormat.OTHER);
            } else {
                formats.add(max == 1 ? StageFormat.ROUND_ROBIN : StageFormat.DOUBLE_ROUND_ROBIN);
            }
        }
        return formats.size() == 1 ? formats.iterator().next() : StageFormat.OTHER;
    }

    private static Set<String> teamsOf(List<Map<String, String>> rows) {
        Set<String> teams = new LinkedHashSet<>();
        for (Map<String, String> m : rows) {
            for (String t : List.of(v(m, TEAM1), v(m, TEAM2))) {
                if (!isTbd(t)) {
                    teams.add(t);
                }
            }
        }
        return teams;
    }

    static String groupLabel(String tab) {
        Matcher m = GROUP_TAB.matcher(tab);
        if (m.find()) {
            String prefix =
                    switch (m.group(1).toLowerCase(Locale.ROOT)) {
                        case "week" -> "W";
                        case "day" -> "J";
                        default -> "R";
                    };
            return prefix + m.group(2);
        }
        return tab.isBlank() ? "Journee" : truncate(tab.trim(), 50);
    }

    static String koLabel(String tab) {
        for (Map.Entry<Pattern, String> e : KO_LABELS) {
            if (e.getKey().matcher(tab.trim()).find()) {
                return e.getValue();
            }
        }
        return tab.isBlank() ? "Playoffs" : truncate(tab.trim(), 45);
    }

    static BestOf bestOf(String raw) {
        return switch (raw.trim()) {
            case "", "1" -> BestOf.BO1;
            case "2" -> BestOf.BO2;
            case "3" -> BestOf.BO3;
            default -> BestOf.BO5;
        };
    }

    private static BestOf majorityBestOf(List<Map<String, String>> rows) {
        Set<BestOf> all = new HashSet<>();
        rows.forEach(m -> all.add(bestOf(v(m, "BestOf"))));
        return all.size() == 1 ? all.iterator().next() : null;
    }

    /** Coup d'envoi en heure de Paris (Leaguepedia donne l'heure UTC). */
    static Optional<LocalDateTime> kickoff(Map<String, String> m) {
        String raw = v(m, "DateTime_UTC");
        if (raw.length() < 19) {
            return Optional.empty();
        }
        try {
            LocalDateTime utc = LocalDateTime.parse(raw.substring(0, 19).replace(' ', 'T'));
            ZonedDateTime paris = utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(PARIS);
            return Optional.of(paris.toLocalDateTime());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    /** Equipes (noms Leaguepedia) presentes dans les matchs du plan. */
    public static Set<String> teamNames(List<CompetitionPlan> competitions) {
        Set<String> names = new java.util.TreeSet<>();
        for (CompetitionPlan c : competitions) {
            for (StagePlan s : c.stages()) {
                for (MatchPlan m : s.matches()) {
                    if (m.team1() != null) {
                        names.add(m.team1());
                    }
                    if (m.team2() != null) {
                        names.add(m.team2());
                    }
                }
            }
        }
        return names;
    }

    // ---------------------------------------------------------------------------------------
    // Effectifs
    // ---------------------------------------------------------------------------------------

    /** Joueur d'un effectif, encore designe par sa page Leaguepedia. */
    public record RosterSlot(String page, String team, Position position, LocalDate joinDate) {}

    /** Depart d'un joueur (page Leaguepedia) de l'equipe, le jour donne. */
    public record Leave(String page, String team, LocalDate date) {}

    public record Rosters(List<RosterSlot> slots, List<Leave> leaves) {}

    /**
     * Effectif actuel de chaque equipe. Les joueurs inscrits au tournoi (TournamentPlayers)
     * font foi ; un poste sans inscrit est complete par la fiche Leaguepedia du joueur
     * (Players.Team), en gardant la plus recente arrivee (les autres sont souvent en academie).
     * Un joueur dont le dernier mouvement dans l'equipe (RosterChanges) est un depart n'en fait
     * plus partie.
     *
     * @param pageOf lien Leaguepedia (pseudo, redirection) -> page du joueur
     */
    public static Rosters rosters(
            Set<String> teams,
            List<Map<String, String>> tournamentPlayers,
            List<Map<String, String>> players,
            List<Map<String, String>> rosterChanges,
            UnaryOperator<String> pageOf) {
        Map<String, String> teamByLower = new HashMap<>();
        teams.forEach(t -> teamByLower.put(t.toLowerCase(Locale.ROOT), t));

        // Dernier mouvement de chaque joueur dans chaque equipe (a date egale, l'arrivee l'emporte :
        // une prolongation s'ecrit "depart + arrivee" le meme jour).
        Map<String, Map<String, String>> lastMove = new HashMap<>();
        for (Map<String, String> rc : rosterChanges) {
            String team = teamByLower.get(v(rc, "Team").toLowerCase(Locale.ROOT));
            if (team == null
                    || laneOf(v(rc, "Roles")) == null
                    || v(rc, DATE_SORT).length() < 10) {
                continue;
            }
            String key = pageOf.apply(v(rc, "Player")).toLowerCase(Locale.ROOT) + "|" + team;
            Map<String, String> previous = lastMove.get(key);
            if (previous == null || moveOrder(rc).compareTo(moveOrder(previous)) >= 0) {
                lastMove.put(key, rc);
            }
        }

        // Candidats par equipe et par poste : inscrits au tournoi, puis fiches joueur.
        Map<String, Map<Position, Map<String, Boolean>>> candidates = new TreeMap<>();
        for (Map<String, String> tp : tournamentPlayers) {
            addCandidate(
                    candidates, teamByLower, v(tp, "Team"), pageOf.apply(v(tp, "Link")), laneOf(v(tp, "Role")), true);
        }
        for (Map<String, String> p : players) {
            addCandidate(candidates, teamByLower, v(p, "Team"), v(p, OVERVIEW_PAGE), laneOf(v(p, "Role")), false);
        }

        Map<String, RosterSlot> byPage = new LinkedHashMap<>();
        for (var team : candidates.entrySet()) {
            for (var lane : team.getValue().entrySet()) {
                List<RosterSlot> slots = new ArrayList<>();
                boolean anyRegistered = lane.getValue().containsValue(true);
                for (var c : lane.getValue().entrySet()) {
                    Map<String, String> move = lastMove.get(c.getKey().toLowerCase(Locale.ROOT) + "|" + team.getKey());
                    if (move != null && "Leave".equals(v(move, DIRECTION))) {
                        continue;
                    }
                    if (anyRegistered && !c.getValue()) {
                        continue;
                    }
                    LocalDate join =
                            move == null ? null : parseDate(v(move, DATE_SORT)).orElse(null);
                    slots.add(new RosterSlot(c.getKey(), team.getKey(), lane.getKey(), join));
                }
                if (!anyRegistered && slots.size() > 1) {
                    slots = List.of(slots.stream()
                            .max(Comparator.comparing(
                                    RosterSlot::joinDate, Comparator.nullsFirst(Comparator.naturalOrder())))
                            .orElseThrow());
                }
                for (RosterSlot slot : slots) {
                    // Un joueur dans deux effectifs : la plus recente arrivee l'emporte.
                    byPage.merge(slot.page(), slot, (a, b) -> laterJoin(a, b) ? a : b);
                }
            }
        }

        List<Leave> leaves = new ArrayList<>();
        for (Map<String, String> move : lastMove.values()) {
            if (!"Leave".equals(v(move, DIRECTION))) {
                continue;
            }
            String page = pageOf.apply(v(move, "Player"));
            String team = teamByLower.get(v(move, "Team").toLowerCase(Locale.ROOT));
            RosterSlot kept = byPage.get(page);
            if (kept == null || !kept.team().equals(team)) {
                leaves.add(new Leave(page, team, parseDate(v(move, DATE_SORT)).orElseThrow()));
            }
        }
        leaves.sort(Comparator.comparing(Leave::date).thenComparing(Leave::page));
        return new Rosters(new ArrayList<>(byPage.values()), leaves);
    }

    // ---------------------------------------------------------------------------------------
    // Mercato
    // ---------------------------------------------------------------------------------------

    /** Ecart maximal entre un depart et l'arrivee qui le suit pour y voir un seul transfert. */
    static final int PAIRING_DAYS = 90;
    /** Arrivee annoncee juste avant le depart de l'ancienne equipe : meme transfert. */
    static final int EARLY_JOIN_DAYS = 7;

    /**
     * Transfert d'un joueur (page Leaguepedia) : equipe quittee et equipe rejointe (noms
     * Leaguepedia, nulle si aucune : agent libre, retraite, debutant), a la date donnee.
     */
    public record Move(String page, String fromTeam, String toTeam, LocalDate date, Position position) {}

    /** Mouvement brut de RosterChanges, une fois nettoye. */
    private record RosterEvent(String page, String team, LocalDate date, boolean join, Position lane) {}

    /**
     * Equipes des ligues regionales (pas des evenements internationaux) des competitions donnees,
     * avec le code de leur ligue : celles que le mercato suit.
     */
    public static Map<String, String> leagueTeams(List<CompetitionPlan> competitions) {
        Map<String, String> teams = new TreeMap<>();
        for (CompetitionPlan c : competitions) {
            if (c.type() != CompetitionType.REGIONAL_LEAGUE) {
                continue;
            }
            for (String team : teamNames(List.of(c))) {
                teams.put(team, c.code());
            }
        }
        return teams;
    }

    /** Pages des ligues regionales parmi les competitions retenues (calendrier deja joue ou a venir). */
    public static Map<String, String> regionalPages(List<Draft> drafts) {
        Map<String, String> pages = new LinkedHashMap<>();
        for (Draft d : drafts) {
            Map<String, String> main = d.mainPage();
            if (isEvent(main)) {
                continue;
            }
            String code = LEAGUE_CODES.getOrDefault(v(main, LEAGUE), v(main, LEAGUE));
            d.pages().forEach(p -> pages.put(v(p, OVERVIEW_PAGE), code));
        }
        return pages;
    }

    /**
     * Transferts entre {@code from} et {@code to} (inclus) qui touchent au moins une equipe
     * suivie : chaque depart est rapproche de l'arrivee qui le suit (dans les {@value
     * #PAIRING_DAYS} jours), une arrivee seule vient de nulle part, un depart seul ne mene nulle
     * part. Une prolongation (depart et arrivee le meme jour dans la meme equipe) n'est pas un
     * transfert ; les coachs et autres roles hors jeu sont ignores.
     *
     * @param tracked equipes suivies (noms Leaguepedia)
     * @param changes lignes RosterChanges (Player, Team, Date_Sort, Direction, Roles)
     * @param pageOf lien Leaguepedia (pseudo, redirection) -> page du joueur
     */
    public static List<Move> transfers(
            LocalDate from,
            LocalDate to,
            Set<String> tracked,
            List<Map<String, String>> changes,
            UnaryOperator<String> pageOf) {
        Map<String, String> trackedByLower = new HashMap<>();
        tracked.forEach(t -> trackedByLower.put(t.toLowerCase(Locale.ROOT), t));

        Map<String, List<RosterEvent>> byPlayer = new TreeMap<>();
        Set<String> seen = new HashSet<>();
        for (Map<String, String> rc : changes) {
            RosterEvent e = rosterEvent(rc, trackedByLower, pageOf);
            if (e == null || e.date().isBefore(from) || e.date().isAfter(to)) {
                continue;
            }
            String key = (e.page() + "|" + e.team() + "|" + e.date() + "|" + e.join()).toLowerCase(Locale.ROOT);
            if (seen.add(key)) {
                byPlayer.computeIfAbsent(e.page().toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                        .add(e);
            }
        }

        List<Move> moves = new ArrayList<>();
        for (List<RosterEvent> events : byPlayer.values()) {
            for (Move m : pair(withoutExtensions(events))) {
                boolean touchesTracked = (m.fromTeam() != null && tracked.contains(m.fromTeam()))
                        || (m.toTeam() != null && tracked.contains(m.toTeam()));
                if (touchesTracked && !sameTeam(m.fromTeam(), m.toTeam())) {
                    moves.add(m);
                }
            }
        }
        moves.sort(Comparator.comparing(Move::date).thenComparing(Move::page));
        return moves;
    }

    private static RosterEvent rosterEvent(
            Map<String, String> rc, Map<String, String> trackedByLower, UnaryOperator<String> pageOf) {
        String direction = v(rc, DIRECTION);
        String link = v(rc, "Player").trim();
        String team = v(rc, "Team").trim();
        Position lane = laneOf(v(rc, "Roles"));
        LocalDate date = parseDate(v(rc, DATE_SORT)).orElse(null);
        if (!("Join".equals(direction) || "Leave".equals(direction))
                || link.isEmpty()
                || team.isEmpty()
                || lane == null
                || date == null) {
            return null;
        }
        String canonical = trackedByLower.getOrDefault(team.toLowerCase(Locale.ROOT), team);
        return new RosterEvent(pageOf.apply(link), canonical, date, "Join".equals(direction), lane);
    }

    /**
     * Mouvements d'un joueur dans l'ordre (a date egale, le depart d'abord), sans les
     * prolongations ni les mouvements saisis deux fois.
     */
    private static List<RosterEvent> withoutExtensions(List<RosterEvent> events) {
        List<RosterEvent> sorted = new ArrayList<>(events);
        sorted.sort(Comparator.comparing(RosterEvent::date)
                .thenComparing(RosterEvent::join)
                .thenComparing(RosterEvent::team));
        List<RosterEvent> kept = new ArrayList<>();
        for (RosterEvent e : sorted) {
            boolean extension = sorted.stream()
                    .anyMatch(o -> o.join() != e.join() && o.date().equals(e.date()) && sameTeam(o.team(), e.team()));
            if (extension) {
                continue;
            }
            // Meme mouvement saisi deux fois (annonce puis officialisation) : un seul depart (le
            // dernier, le plus proche de l'arrivee), une seule arrivee (la premiere).
            RosterEvent previous = kept.isEmpty() ? null : kept.get(kept.size() - 1);
            if (previous != null && previous.join() == e.join() && sameTeam(previous.team(), e.team())) {
                if (!e.join()) {
                    kept.set(kept.size() - 1, e);
                }
                continue;
            }
            kept.add(e);
        }
        return kept;
    }

    private static List<Move> pair(List<RosterEvent> events) {
        List<Move> moves = new ArrayList<>();
        int i = 0;
        while (i < events.size()) {
            RosterEvent e = events.get(i);
            RosterEvent next = i + 1 < events.size() ? events.get(i + 1) : null;
            if (!e.join()) {
                if (next != null && next.join() && within(e.date(), next.date(), PAIRING_DAYS)) {
                    moves.add(new Move(e.page(), e.team(), next.team(), next.date(), next.lane()));
                    i += 2;
                } else {
                    moves.add(new Move(e.page(), e.team(), null, e.date(), e.lane()));
                    i++;
                }
            } else if (next != null
                    && !next.join()
                    && !sameTeam(next.team(), e.team())
                    && within(e.date(), next.date(), EARLY_JOIN_DAYS)) {
                moves.add(new Move(e.page(), next.team(), e.team(), e.date(), e.lane()));
                i += 2;
            } else {
                moves.add(new Move(e.page(), null, e.team(), e.date(), e.lane()));
                i++;
            }
        }
        return moves;
    }

    /** {@code later} au plus {@code days} jours apres {@code earlier} (et pas avant). */
    private static boolean within(LocalDate earlier, LocalDate later, int days) {
        return !later.isBefore(earlier) && !later.isAfter(earlier.plusDays(days));
    }

    private static boolean sameTeam(String a, String b) {
        return a != null && b != null && a.equalsIgnoreCase(b);
    }

    private static void addCandidate(
            Map<String, Map<Position, Map<String, Boolean>>> candidates,
            Map<String, String> teamByLower,
            String rawTeam,
            String page,
            Position lane,
            boolean registered) {
        String team = teamByLower.get(rawTeam.toLowerCase(Locale.ROOT));
        if (team == null || lane == null || page.isBlank()) {
            return;
        }
        candidates
                .computeIfAbsent(team, k -> new TreeMap<>())
                .computeIfAbsent(lane, k -> new LinkedHashMap<>())
                .merge(page, registered, (a, b) -> a || b);
    }

    private static boolean laterJoin(RosterSlot a, RosterSlot b) {
        if (b.joinDate() == null) {
            return true;
        }
        return a.joinDate() != null && !a.joinDate().isBefore(b.joinDate());
    }

    private static String moveOrder(Map<String, String> rc) {
        return v(rc, DATE_SORT).substring(0, 10) + ("Join".equals(v(rc, DIRECTION)) ? "1" : "0");
    }

    /** Poste de jeu d'un role Leaguepedia ("Mid", "['Bot']"...), nul pour un coach, un streamer... */
    static Position laneOf(String role) {
        Matcher m = LANE.matcher(role);
        if (!m.find()) {
            return null;
        }
        return switch (m.group(1).toLowerCase(Locale.ROOT)) {
            case "top" -> Position.TOP;
            case "jungle" -> Position.JGL;
            case "mid" -> Position.MID;
            case "support" -> Position.SUPP;
            default -> Position.ADC;
        };
    }

    // ---------------------------------------------------------------------------------------
    // Pays
    // ---------------------------------------------------------------------------------------

    private static final Map<String, String> COUNTRIES = countries();

    private static Map<String, String> countries() {
        Map<String, String> codes = new HashMap<>();
        for (String code : Locale.getISOCountries()) {
            codes.put(new Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH), code);
        }
        String[][] aliases = {
            {"United States", "US"},
            {"USA", "US"},
            {"South Korea", "KR"},
            {"Korea", "KR"},
            {"Republic of Korea", "KR"},
            {"United Kingdom", "GB"},
            {"England", "GB"},
            {"Scotland", "GB"},
            {"Wales", "GB"},
            {"Northern Ireland", "GB"},
            {"Czechia", "CZ"},
            {"Czech Republic", "CZ"},
            {"Russia", "RU"},
            {"Taiwan", "TW"},
            {"Vietnam", "VN"},
            {"Hong Kong", "HK"},
            {"Macau", "MO"},
            {"Macao", "MO"},
            {"Turkey", "TR"},
            {"Türkiye", "TR"},
            {"Bosnia", "BA"},
            {"Bosnia and Herzegovina", "BA"},
            {"North Macedonia", "MK"},
            {"Macedonia", "MK"},
            {"Moldova", "MD"},
            {"Ivory Coast", "CI"},
            {"Côte d'Ivoire", "CI"},
            {"Kosovo", "XK"},
            {"Laos", "LA"},
            {"Iran", "IR"},
            {"Syria", "SY"},
            {"Palestine", "PS"},
            {"Bolivia", "BO"},
            {"Venezuela", "VE"},
            {"Netherlands", "NL"},
            {"The Netherlands", "NL"},
            {"Philippines", "PH"},
            {"United Arab Emirates", "AE"},
            {"UAE", "AE"},
            {"Mainland China", "CN"},
            {"China", "CN"},
            {"Slovakia", "SK"},
            {"Brunei", "BN"},
            {"Cape Verde", "CV"}
        };
        for (String[] a : aliases) {
            codes.put(a[0], a[1]);
        }
        return codes;
    }

    /** Code ISO a deux lettres d'un pays Leaguepedia ("South Korea" -> "KR"), nul si inconnu. */
    public static String countryCode(String country) {
        return country == null || country.isBlank() ? null : COUNTRIES.get(country.trim());
    }

    // ---------------------------------------------------------------------------------------
    // Outils
    // ---------------------------------------------------------------------------------------

    static String v(Map<String, String> row, String key) {
        return Objects.requireNonNullElse(row.get(key), "");
    }

    static boolean isTbd(String team) {
        return team == null || team.isBlank() || TBD.equalsIgnoreCase(team.trim());
    }

    private static String teamOrNull(String team) {
        return isTbd(team) ? null : team;
    }

    static Optional<LocalDate> parseDate(String raw) {
        if (raw == null || raw.length() < 10) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(raw.substring(0, 10)));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static String orLast(String value) {
        return value.isBlank() ? "9999" : value;
    }

    private static int toInt(String value) {
        return value.matches("\\d+") ? Integer.parseInt(value) : 0;
    }

    public static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
