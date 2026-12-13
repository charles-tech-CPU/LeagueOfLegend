package com.charles.lolresults.leaguepedia;

import static org.assertj.core.api.Assertions.assertThat;

import com.charles.lolresults.domain.BestOf;
import com.charles.lolresults.domain.CompetitionSplit;
import com.charles.lolresults.domain.CompetitionType;
import com.charles.lolresults.domain.MatchPhase;
import com.charles.lolresults.domain.Position;
import com.charles.lolresults.domain.StageFormat;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner.Draft;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner.Rosters;
import com.charles.lolresults.leaguepedia.SeasonPlan.CompetitionPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.MatchPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.StagePlan;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

public class LeaguepediaPlannerTest {

    public static Map<String, String> row(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    static Map<String, String> tournament(
            String name, String page, String league, String region, String start, boolean playoffs) {
        return row(
                "Name",
                name,
                "OverviewPage",
                page,
                "League",
                league,
                "Region",
                region,
                "DateStart",
                start,
                "Year",
                "2027",
                "IsOfficial",
                "1",
                "IsQualifier",
                "0",
                "IsPlayoffs",
                playoffs ? "1" : "0");
    }

    public static Map<String, String> match(
            String page, String id, String t1, String t2, String utc, String tab, String bo) {
        return row(
                "OverviewPage",
                page,
                "MatchId",
                id,
                "Team1",
                t1,
                "Team2",
                t2,
                "DateTime_UTC",
                utc,
                "Tab",
                tab,
                "BestOf",
                bo,
                "N_TabInPage",
                "1",
                "N_MatchInTab",
                "1");
    }

    private static final String LEC = "LoL EMEA Championship";
    private static final String WINTER = "LEC/2027 Season/Winter Season";
    private static final String WINTER_PO = "LEC/2027 Season/Winter Playoffs";

    @Test
    void regroupeSaisonEtPlayoffsEtIgnoreQualifsEtAutresLigues() {
        List<Map<String, String>> tournaments = List.of(
                tournament("LEC 2027 Winter Playoffs", WINTER_PO, LEC, "EMEA", "2027-02-27", true),
                tournament("LEC 2027 Winter", WINTER, LEC, "EMEA", "2027-01-15", false),
                tournament(
                        "LCS 2027 Lock-In",
                        "LCS/2027 Season/Lock-In",
                        "League of Legends Championship Series",
                        "North America",
                        "2027-01-23",
                        false),
                tournament(
                        "LCS 2027 Promotion",
                        "LCS/2027 Season/Promotion",
                        "League of Legends Championship Series",
                        "North America",
                        "2026-10-05",
                        false),
                tournament(
                        "LFL 2027 Spring", "LFL/2027 Season/Spring", "La Ligue Francaise", "EMEA", "2027-01-10", false),
                tournament("LEC 2026 Summer", "LEC/2026 Season/Summer Season", LEC, "EMEA", "2026-06-01", false));

        List<Draft> drafts = LeaguepediaPlanner.selectCompetitions(2027, tournaments);

        assertThat(drafts).hasSize(2);
        Draft lec = drafts.get(0);
        assertThat(lec.split()).isEqualTo(CompetitionSplit.WINTER);
        assertThat(lec.pages()).extracting(p -> p.get("OverviewPage")).containsExactly(WINTER, WINTER_PO);
        assertThat(lec.mainPage().get("OverviewPage")).isEqualTo(WINTER);
        assertThat(drafts.get(1).split()).isNull();
    }

    @Test
    void playoffsSansSplitRejoignentLaSaisonDeLaLigue() {
        String league = "League of Legends Championship Series";
        List<Draft> drafts = LeaguepediaPlanner.selectCompetitions(
                2027,
                List.of(
                        tournament("LCS 2027 Lock-In", "LCS/Lock-In", league, "North America", "2027-01-23", false),
                        tournament(
                                "LCS 2027 Lock-In Playoffs",
                                "LCS/Lock-In Playoffs",
                                league,
                                "North America",
                                "2027-02-10",
                                true)));
        assertThat(drafts).hasSize(1);
        assertThat(drafts.get(0).pages()).hasSize(2);
    }

    @Test
    void saisonReguliereEtBracketAVenir() {
        List<Draft> drafts = LeaguepediaPlanner.selectCompetitions(
                2027,
                List.of(
                        tournament("LEC 2027 Winter", WINTER, LEC, "EMEA", "2027-01-15", false),
                        tournament("LEC 2027 Winter Playoffs", WINTER_PO, LEC, "EMEA", "2027-02-27", true)));
        List<Map<String, String>> matches = new ArrayList<>();
        String[] teams = {"G2 Esports", "Fnatic", "Karmine Corp"};
        int n = 0;
        for (int i = 0; i < teams.length; i++) {
            for (int j = i + 1; j < teams.length; j++) {
                n++;
                matches.add(match(
                        WINTER, WINTER + "_Week 1_" + n, teams[i], teams[j], "2027-01-15 16:00:00", "Week 1", "3"));
            }
        }
        matches.add(
                match(WINTER, WINTER + "_Tie_1", "G2 Esports", "Fnatic", "2027-01-20 16:00:00", "Tiebreakers", "1"));
        matches.add(match(WINTER_PO, "PO_1", "G2 Esports", "TBD", "2027-02-27 17:00:00", "Upper Semifinals", "5"));
        matches.add(match(WINTER_PO, "PO_2", "TBD", "TBD", "2027-02-28 17:00:00", "Lower Round 1", "5"));
        matches.add(match(WINTER_PO, "PO_3", "TBD", "TBD", "", "Finals", "5"));
        matches.add(match(WINTER, "skip", "TBD", "Fnatic", "2027-01-16 16:00:00", "Week 1", "3"));

        List<CompetitionPlan> plans = LeaguepediaPlanner.buildCompetitions(2027, drafts, matches);

        assertThat(plans).hasSize(1);
        CompetitionPlan lec = plans.get(0);
        assertThat(lec.sourceKey()).isEqualTo("leaguepedia:" + WINTER);
        assertThat(lec.code()).isEqualTo("LEC");
        assertThat(lec.name()).isEqualTo("LEC 2027 Winter");
        assertThat(lec.type()).isEqualTo(CompetitionType.REGIONAL_LEAGUE);
        assertThat(lec.region()).isEqualTo("EMEA");
        assertThat(lec.split()).isEqualTo(CompetitionSplit.WINTER);
        assertThat(lec.start()).isEqualTo(LocalDate.of(2027, 1, 15));

        StagePlan regular = lec.stages().get(0);
        assertThat(regular.name()).isEqualTo("Saison reguliere");
        assertThat(regular.format()).isEqualTo(StageFormat.ROUND_ROBIN);
        assertThat(regular.bestOf()).isEqualTo(BestOf.BO3);
        assertThat(regular.teamCount()).isEqualTo(3);
        assertThat(regular.matches()).hasSize(4);
        MatchPlan first = regular.matches().get(0);
        assertThat(first.roundLabel()).isEqualTo("W1");
        assertThat(first.time()).isEqualTo(LocalTime.of(17, 0)); // 16h UTC = 17h a Paris en hiver
        assertThat(first.phase()).isEqualTo(MatchPhase.REGULAR_SEASON);
        assertThat(regular.matches().get(3).bracketSide()).isEqualTo("TIEBREAKER");

        StagePlan playoffs = lec.stages().get(1);
        assertThat(playoffs.name()).isEqualTo("Playoffs");
        assertThat(playoffs.format()).isEqualTo(StageFormat.DOUBLE_ELIMINATION);
        assertThat(playoffs.matches())
                .extracting(MatchPlan::bracketSide)
                .containsExactly("UPPER", "LOWER", "GRAND_FINAL");
        assertThat(playoffs.matches().get(0).team2()).isNull();
        assertThat(playoffs.matches().get(2).date()).isEqualTo(LocalDate.of(2027, 1, 15)); // sans horaire : debut
        assertThat(LeaguepediaPlanner.teamNames(plans)).containsExactly("Fnatic", "G2 Esports", "Karmine Corp");
    }

    @Test
    void evenementInternationalAvecPoulesEtSuisse() {
        String page = "2027 Mid-Season Invitational";
        Map<String, String> msi =
                tournament("MSI 2027", page, "Mid-Season Invitational", "International", "2027-06-27", false);
        List<Map<String, String>> matches = new ArrayList<>();
        String[][] pools = {{"A1", "A2", "A3"}, {"B1", "B2", "B3"}};
        int n = 0;
        for (String[] pool : pools) {
            for (int i = 0; i < 3; i++) {
                for (int j = i + 1; j < 3; j++) {
                    n++;
                    matches.add(match(page, "g" + n, pool[i], pool[j], "2027-06-27 10:00:00", "Day 1", "1"));
                    matches.add(match(page, "r" + n, pool[j], pool[i], "2027-06-28 10:00:00", "Day 2", "1"));
                }
            }
        }
        matches.add(match(page, "s1", "A1", "B1", "2027-07-01 10:00:00", "Swiss Round 1", "3"));

        CompetitionPlan plan = LeaguepediaPlanner.buildCompetitions(
                        2027, LeaguepediaPlanner.selectCompetitions(2027, List.of(msi)), matches)
                .get(0);

        assertThat(plan.type()).isEqualTo(CompetitionType.INTERNATIONAL_EVENT);
        assertThat(plan.split()).isNull();
        assertThat(plan.region()).isNull();
        StagePlan groups = plan.stages().get(0);
        assertThat(groups.name()).isEqualTo("Phase de groupes");
        assertThat(groups.format()).isEqualTo(StageFormat.DOUBLE_ROUND_ROBIN);
        assertThat(groups.groups()).containsExactly("Groupe A", "Groupe B");
        assertThat(groups.matches()).extracting(MatchPlan::roundLabel).contains("J1", "J2");
        StagePlan swiss = plan.stages().get(1);
        assertThat(swiss.format()).isEqualTo(StageFormat.SWISS);
        assertThat(swiss.matches().get(0).bracketSide()).isEqualTo("SWISS_STAGE");
    }

    @Test
    void competitionSansMatchPublieEstIgnoree() {
        List<Draft> drafts = LeaguepediaPlanner.selectCompetitions(
                2027, List.of(tournament("LEC 2027 Spring", "LEC/2027 Season/Spring Season", LEC, "EMEA", "", false)));
        assertThat(LeaguepediaPlanner.buildCompetitions(2027, drafts, List.of()))
                .isEmpty();
    }

    @Test
    void effectifsInscritsFicheJoueurEtDeparts() {
        Set<String> teams = Set.of("G2 Esports", "Fnatic");
        List<Map<String, String>> registered = List.of(
                row("Team", "G2 Esports", "Link", "Caps", "Role", "Mid"),
                row("Team", "G2 Esports", "Link", "Duffman", "Role", "Coach"),
                row("Team", "G2 Esports", "Link", "rooster", "Role", "Top"));
        List<Map<String, String>> players = List.of(
                row("OverviewPage", "Send0o", "Team", "G2 Esports", "Role", "Top"),
                row("OverviewPage", "Hans Sama", "Team", "G2 Esports", "Role", "Bot"),
                row("OverviewPage", "Sola", "Team", "G2 Esports", "Role", "Bot"),
                row("OverviewPage", "Vladi", "Team", "Fnatic", "Role", "Mid"),
                row("OverviewPage", "Upset", "Team", "Fnatic", "Role", "Bot"));
        List<Map<String, String>> changes = List.of(
                row(
                        "Player",
                        "Hans Sama",
                        "Team",
                        "G2 Esports",
                        "Date_Sort",
                        "2026-11-30 00:00:00",
                        "Direction",
                        "Leave",
                        "Roles",
                        "['Bot']"),
                row(
                        "Player",
                        "Hans Sama",
                        "Team",
                        "G2 Esports",
                        "Date_Sort",
                        "2026-11-30 00:00:00",
                        "Direction",
                        "Join",
                        "Roles",
                        "['Bot']"),
                row(
                        "Player",
                        "Sola",
                        "Team",
                        "G2 Esports",
                        "Date_Sort",
                        "2026-01-13 00:00:00",
                        "Direction",
                        "Join",
                        "Roles",
                        "['Bot']"),
                row(
                        "Player",
                        "Upset",
                        "Team",
                        "Fnatic",
                        "Date_Sort",
                        "2026-11-20 00:00:00",
                        "Direction",
                        "Leave",
                        "Roles",
                        "['Bot']"),
                row(
                        "Player",
                        "GrabbZ",
                        "Team",
                        "Fnatic",
                        "Date_Sort",
                        "2026-12-07 00:00:00",
                        "Direction",
                        "Leave",
                        "Roles",
                        "['Head Coach']"),
                row(
                        "Player",
                        "BrokenBlade",
                        "Team",
                        "G2 Esports",
                        "Date_Sort",
                        "2026-11-27 00:00:00",
                        "Direction",
                        "Leave",
                        "Roles",
                        "['Top']"));
        UnaryOperator<String> pageOf = link -> link.equals("rooster") ? "Rooster" : link;

        Rosters rosters = LeaguepediaPlanner.rosters(teams, registered, players, changes, pageOf);

        assertThat(rosters.slots())
                .extracting(s -> s.team() + ":" + s.position() + ":" + s.page())
                .containsExactlyInAnyOrder(
                        "G2 Esports:TOP:Rooster",
                        "G2 Esports:MID:Caps",
                        "G2 Esports:ADC:Hans Sama",
                        "Fnatic:MID:Vladi");
        assertThat(rosters.slots().stream()
                        .filter(s -> s.page().equals("Hans Sama"))
                        .findFirst()
                        .orElseThrow()
                        .joinDate())
                .isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(rosters.leaves())
                .extracting(l -> l.page() + "@" + l.team())
                .containsExactly("Upset@Fnatic", "BrokenBlade@G2 Esports");
    }

    @Test
    void outils() {
        assertThat(LeaguepediaPlanner.laneOf("['Jungle']")).isEqualTo(Position.JGL);
        assertThat(LeaguepediaPlanner.laneOf("Support")).isEqualTo(Position.SUPP);
        assertThat(LeaguepediaPlanner.laneOf("Top")).isEqualTo(Position.TOP);
        assertThat(LeaguepediaPlanner.laneOf("Coach")).isNull();
        assertThat(LeaguepediaPlanner.countryCode("South Korea")).isEqualTo("KR");
        assertThat(LeaguepediaPlanner.countryCode("France")).isEqualTo("FR");
        assertThat(LeaguepediaPlanner.countryCode("")).isNull();
        assertThat(LeaguepediaPlanner.bestOf("")).isEqualTo(BestOf.BO1);
        assertThat(LeaguepediaPlanner.bestOf("2")).isEqualTo(BestOf.BO2);
        assertThat(LeaguepediaPlanner.bestOf("5")).isEqualTo(BestOf.BO5);
        assertThat(LeaguepediaPlanner.groupLabel("Round 3")).isEqualTo("R3");
        assertThat(LeaguepediaPlanner.groupLabel("")).isEqualTo("Journee");
        assertThat(LeaguepediaPlanner.groupLabel("Group Stage")).isEqualTo("Group Stage");
        assertThat(LeaguepediaPlanner.koLabel("Quarterfinals")).isEqualTo("Quart de finale");
        assertThat(LeaguepediaPlanner.koLabel("")).isEqualTo("Playoffs");
        assertThat(LeaguepediaPlanner.bracketSide("Third Place Match", false, true, false))
                .isEqualTo("PLACEMENT");
        assertThat(LeaguepediaPlanner.bracketSide("Finals", true, true, false)).isEqualTo("PLAY_IN");
        assertThat(LeaguepediaPlanner.bracketSide("Finals", false, false, false))
                .isEqualTo("BRACKET");
        assertThat(LeaguepediaPlanner.explicitSplit(row("Name", "LPL 2027 Split 2")))
                .isEqualTo(CompetitionSplit.SPRING);
        assertThat(LeaguepediaPlanner.explicitSplit(row("Name", "CBLOL 2027 Split 1")))
                .isEqualTo(CompetitionSplit.WINTER);
        assertThat(LeaguepediaPlanner.explicitSplit(row("Name", "LLA 2027 Opening")))
                .isEqualTo(CompetitionSplit.SPRING);
        assertThat(LeaguepediaPlanner.explicitSplit(row("Name", "LLA 2027 Closing")))
                .isEqualTo(CompetitionSplit.SUMMER);
        assertThat(LeaguepediaPlanner.explicitSplit(row("Name", "CBLOL Cup 2027")))
                .isNull();
        assertThat(LeaguepediaPlanner.monthSplit(LocalDate.of(2027, 4, 1))).isEqualTo(CompetitionSplit.SPRING);
        assertThat(LeaguepediaPlanner.monthSplit(LocalDate.of(2027, 7, 1))).isEqualTo(CompetitionSplit.SUMMER);
        assertThat(LeaguepediaPlanner.monthSplit(null)).isNull();
        assertThat(LeaguepediaPlanner.seasonOf(row("Name", "BLL Season 3", "Year", "2027")))
                .isEqualTo(2027);
        assertThat(LeaguepediaPlanner.kickoff(row("DateTime_UTC", "n/a 2027-01-01 x")))
                .isEmpty();
        assertThat(LeaguepediaPlanner.parseDate("bad-date-xx")).isEmpty();
    }
}
