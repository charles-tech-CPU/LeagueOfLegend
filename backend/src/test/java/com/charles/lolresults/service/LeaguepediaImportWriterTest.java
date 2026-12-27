package com.charles.lolresults.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.charles.lolresults.domain.BestOf;
import com.charles.lolresults.domain.Competition;
import com.charles.lolresults.domain.CompetitionGroup;
import com.charles.lolresults.domain.CompetitionSplit;
import com.charles.lolresults.domain.CompetitionStage;
import com.charles.lolresults.domain.CompetitionType;
import com.charles.lolresults.domain.Match;
import com.charles.lolresults.domain.MatchPhase;
import com.charles.lolresults.domain.MatchStatus;
import com.charles.lolresults.domain.MercatoTransfer;
import com.charles.lolresults.domain.Player;
import com.charles.lolresults.domain.PlayerStint;
import com.charles.lolresults.domain.Position;
import com.charles.lolresults.domain.StageFormat;
import com.charles.lolresults.domain.Team;
import com.charles.lolresults.domain.TeamName;
import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.SeasonPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.CompetitionPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.Departure;
import com.charles.lolresults.leaguepedia.SeasonPlan.MatchPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.PlayerInfo;
import com.charles.lolresults.leaguepedia.SeasonPlan.RosterEntry;
import com.charles.lolresults.leaguepedia.SeasonPlan.StagePlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.TeamInfo;
import com.charles.lolresults.leaguepedia.SeasonPlan.TransferPlan;
import com.charles.lolresults.repository.CompetitionGroupRepository;
import com.charles.lolresults.repository.CompetitionRepository;
import com.charles.lolresults.repository.CompetitionStageRepository;
import com.charles.lolresults.repository.MatchRepository;
import com.charles.lolresults.repository.MercatoTransferRepository;
import com.charles.lolresults.repository.PlayerRepository;
import com.charles.lolresults.repository.PlayerStintRepository;
import com.charles.lolresults.repository.TeamNameRepository;
import com.charles.lolresults.repository.TeamRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LeaguepediaImportWriterTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 13);
    private static final String KEY = "leaguepedia:LEC/2027 Season/Winter Season";

    @Mock
    private CompetitionRepository competitionRepository;

    @Mock
    private CompetitionStageRepository stageRepository;

    @Mock
    private CompetitionGroupRepository groupRepository;

    @Mock
    private MatchRepository matchRepository;

    @Mock
    private TeamRepository teamRepository;

    @Mock
    private TeamNameRepository teamNameRepository;

    @Mock
    private PlayerRepository playerRepository;

    @Mock
    private PlayerStintRepository stintRepository;

    @Mock
    private MercatoTransferRepository transferRepository;

    @InjectMocks
    private LeaguepediaImportWriter writer;

    /** "Base" en memoire. */
    private final List<Team> teams = new ArrayList<>();

    private final List<Competition> competitions = new ArrayList<>();
    private final List<CompetitionStage> stages = new ArrayList<>();
    private final List<Match> matches = new ArrayList<>();
    private final List<Player> players = new ArrayList<>();
    private final List<PlayerStint> stints = new ArrayList<>();
    private final List<TeamName> teamNames = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(100);

    private Team g2;
    private Team fnc;

    @BeforeEach
    void setUp() {
        g2 = team("G2", "G2 Esports");
        fnc = team("FNC", "Fnatic");
        team("RGE", "Rogue");
        team("NV", "Nova Esports");

        when(teamRepository.findAll()).thenReturn(teams);
        when(teamRepository.save(any(Team.class)))
                .thenAnswer(i -> store(teams, i.getArgument(0, Team.class), Team::getId, Team::setId));
        when(teamNameRepository.findByTeamId(anyLong()))
                .thenAnswer(i -> teamNames.stream()
                        .filter(n -> n.getTeam().getId().equals(i.getArgument(0)))
                        .toList());
        when(teamNameRepository.save(any(TeamName.class))).thenAnswer(i -> {
            TeamName n = i.getArgument(0, TeamName.class);
            // Comme la contrainte uq_team_name_history (equipe, nom) en base
            if (n.getId() == null
                    && teamNames.stream()
                            .anyMatch(o ->
                                    o.getTeam() == n.getTeam() && o.getName().equals(n.getName()))) {
                throw new org.springframework.dao.DataIntegrityViolationException(
                        "uq_team_name_history : " + n.getName());
            }
            return store(teamNames, n, TeamName::getId, TeamName::setId);
        });

        when(competitionRepository.findBySourceKey(anyString()))
                .thenAnswer(i -> competitions.stream()
                        .filter(c -> i.getArgument(0).equals(c.getSourceKey()))
                        .findFirst());
        when(competitionRepository.findByName(anyString()))
                .thenAnswer(i -> competitions.stream()
                        .filter(c -> i.getArgument(0).equals(c.getName()))
                        .findFirst());
        when(competitionRepository.save(any(Competition.class)))
                .thenAnswer(i -> store(
                        competitions, i.getArgument(0, Competition.class), Competition::getId, Competition::setId));
        when(stageRepository.findByCompetitionIdOrderByPosition(anyLong()))
                .thenAnswer(i -> stages.stream()
                        .filter(s -> s.getCompetition().getId().equals(i.getArgument(0)))
                        .toList());
        when(stageRepository.save(any(CompetitionStage.class)))
                .thenAnswer(i -> store(
                        stages,
                        i.getArgument(0, CompetitionStage.class),
                        CompetitionStage::getId,
                        CompetitionStage::setId));
        when(groupRepository.findByCompetitionId(anyLong())).thenReturn(List.of());
        when(groupRepository.save(any(CompetitionGroup.class))).thenAnswer(i -> {
            CompetitionGroup g = i.getArgument(0);
            g.setId(ids.incrementAndGet());
            return g;
        });
        when(matchRepository.findBySourceKey(anyString()))
                .thenAnswer(i -> matches.stream()
                        .filter(m -> i.getArgument(0).equals(m.getSourceKey()))
                        .findFirst());
        when(matchRepository.findByCompetitionIdOrderByDateAscTimeAsc(anyLong()))
                .thenAnswer(i -> matches.stream()
                        .filter(m -> m.getCompetition().getId().equals(i.getArgument(0)))
                        .toList());
        when(matchRepository.save(any(Match.class)))
                .thenAnswer(i -> store(matches, i.getArgument(0, Match.class), Match::getId, Match::setId));

        when(playerRepository.findAll()).thenReturn(players);
        when(playerRepository.save(any(Player.class)))
                .thenAnswer(i -> store(players, i.getArgument(0, Player.class), Player::getId, Player::setId));
        when(stintRepository.findByPlayerIdAndEndDateIsNull(anyLong()))
                .thenAnswer(i -> stints.stream()
                        .filter(s -> s.getPlayer().getId().equals(i.getArgument(0)) && s.getEndDate() == null)
                        .findFirst());
        when(stintRepository.save(any(PlayerStint.class)))
                .thenAnswer(i ->
                        store(stints, i.getArgument(0, PlayerStint.class), PlayerStint::getId, PlayerStint::setId));
        when(stintRepository.saveAndFlush(any(PlayerStint.class))).thenAnswer(i -> i.getArgument(0));
    }

    private <T> T store(
            List<T> table,
            T entity,
            java.util.function.Function<T, Long> getId,
            java.util.function.BiConsumer<T, Long> setId) {
        if (getId.apply(entity) == null) {
            setId.accept(entity, ids.incrementAndGet());
            table.add(entity);
        }
        return entity;
    }

    private Team team(String code, String name) {
        Team t = new Team(code, name, "EMEA");
        t.setId(ids.incrementAndGet());
        teams.add(t);
        return t;
    }

    private Player player(String pseudo, Team team, Position position, String sourceKey, LocalDate since) {
        Player p = new Player(team, pseudo, null, position);
        p.setId(ids.incrementAndGet());
        p.setSourceKey(sourceKey);
        players.add(p);
        if (team != null) {
            PlayerStint s = new PlayerStint(p, team, position, since, null);
            s.setId(ids.incrementAndGet());
            stints.add(s);
        }
        return p;
    }

    private static MatchPlan match(String id, String t1, String t2, LocalDate date, String group) {
        return new MatchPlan(
                "leaguepedia:" + id,
                t1,
                t2,
                date,
                LocalTime.of(17, 0),
                BestOf.BO3,
                "W1",
                MatchPhase.REGULAR_SEASON,
                null,
                group);
    }

    private static PlayerInfo info(String page, String... names) {
        return new PlayerInfo(page, page, "KR", Set.of(names.length == 0 ? new String[] {page} : names));
    }

    private SeasonPlan plan(List<MatchPlan> regular, List<RosterEntry> rosters, List<Departure> departures) {
        StagePlan stage =
                new StagePlan("Saison reguliere", StageFormat.ROUND_ROBIN, BestOf.BO3, 3, List.of("Groupe A"), regular);
        CompetitionPlan lec = new CompetitionPlan(
                KEY,
                "LEC",
                "LEC 2027 Winter",
                CompetitionType.REGIONAL_LEAGUE,
                "EMEA",
                2027,
                CompetitionSplit.WINTER,
                LocalDate.of(2027, 1, 15),
                LocalDate.of(2027, 3, 14),
                List.of(stage));
        Map<String, TeamInfo> infos = Map.of(
                "G2 Esports", new TeamInfo("G2 Esports", "G2", "EMEA", Set.of()),
                "Fnatic", new TeamInfo("Fnatic", "FNC", "EMEA", Set.of()),
                "Shifters", new TeamInfo("Shifters", "SHFT", "EMEA", Set.of("Rogue")),
                "Natus Vincere", new TeamInfo("Natus Vincere", null, "EMEA", Set.of()));
        return new SeasonPlan(2027, List.of(lec), infos, rosters, departures, List.of());
    }

    @Test
    void creeCompetitionMatchsEquipesEtJoueursPuisNeRefaitRien() {
        Player caps = player("Caps", g2, Position.MID, "leaguepedia:Caps", LocalDate.of(2018, 11, 1));
        Player mikyx = player("Mikyx", fnc, Position.SUPP, "leaguepedia:Mikyx", LocalDate.of(2025, 12, 19));
        Player labrov = player("Labrov", g2, Position.SUPP, null, LocalDate.of(2024, 12, 11));
        Player unlinked = player("Rooster", null, Position.TOP, null, null);

        SeasonPlan plan = plan(
                List.of(
                        match("m1", "G2 Esports", "Fnatic", LocalDate.of(2027, 1, 15), "Groupe A"),
                        match("m2", "Shifters", "Natus Vincere", LocalDate.of(2027, 1, 16), null)),
                List.of(
                        new RosterEntry(info("Caps"), "G2 Esports", Position.MID, null),
                        new RosterEntry(info("Mikyx"), "G2 Esports", Position.SUPP, LocalDate.of(2026, 11, 30)),
                        new RosterEntry(
                                info("Rooster", "Rooster", "SuTak"),
                                "G2 Esports",
                                Position.TOP,
                                LocalDate.of(2026, 11, 30)),
                        new RosterEntry(info("Lyncas"), "G2 Esports", Position.JGL, LocalDate.of(2026, 11, 30)),
                        new RosterEntry(info("Ghost"), "Unknown Team", Position.ADC, null)),
                List.of(new Departure(info("Labrov"), "G2 Esports", LocalDate.of(2026, 11, 16))));

        LeaguepediaImportDto report = writer.apply(plan, TODAY);

        assertThat(report.competitionsCreated()).isEqualTo(1);
        assertThat(report.competitions()).containsExactly("LEC 2027 Winter");
        assertThat(report.matchesCreated()).isEqualTo(2);
        assertThat(report.teamsRenamed()).isEqualTo(1); // Rogue -> Shifters
        assertThat(report.teamsCreated()).isEqualTo(1); // Natus Vincere : initiales NV deja prises -> NV2
        assertThat(report.playersCreated()).isEqualTo(1); // Lyncas
        assertThat(report.playerMoves()).isEqualTo(2); // Mikyx, Rooster ; Caps reste
        assertThat(report.playerDepartures()).isEqualTo(1);

        Competition lec = competitions.get(0);
        assertThat(lec.getSourceKey()).isEqualTo(KEY);
        assertThat(lec.getSplit()).isEqualTo(CompetitionSplit.WINTER);
        assertThat(stages).hasSize(1);
        assertThat(matches.get(0).getGroup()).isNotNull();
        assertThat(matches.get(0).getTeam1()).isSameAs(g2);
        assertThat(teams).extracting(Team::getName).contains("Shifters").doesNotContain("Rogue");
        assertThat(teams).extracting(Team::getCode).contains("NV2");
        assertThat(teamNames).extracting(TeamName::getName).containsExactly("Rogue", "Shifters");

        assertThat(caps.getTeam()).isSameAs(g2);
        assertThat(mikyx.getTeam()).isSameAs(g2);
        assertThat(stints.stream()
                        .filter(s -> s.getPlayer() == mikyx && s.getTeam() == fnc)
                        .findFirst()
                        .orElseThrow()
                        .getEndDate())
                .isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(unlinked.getSourceKey()).isEqualTo("leaguepedia:Rooster");
        assertThat(unlinked.getTeam()).isSameAs(g2);
        assertThat(unlinked.getNationality()).isEqualTo("KR");
        assertThat(labrov.getTeam()).isNull();
        assertThat(players).extracting(Player::getPseudo).contains("Lyncas").doesNotContain("Ghost");

        LeaguepediaImportDto again = writer.apply(plan, TODAY);
        assertThat(again.competitionsCreated()).isZero();
        assertThat(again.matchesCreated()).isZero();
        assertThat(again.matchesUpdated()).isZero();
        assertThat(again.playerMoves()).isZero();
        assertThat(again.playersCreated()).isZero();
        assertThat(again.playerDepartures()).isZero();
        assertThat(matches).hasSize(2);
    }

    @Test
    void suitLesReportsMaisNeToucheNiAuxMatchsJouesNiAuxSaisiesHomonymes() {
        writer.apply(
                plan(
                        List.of(
                                match("m1", "G2 Esports", "Fnatic", LocalDate.of(2027, 1, 15), null),
                                match("m2", "G2 Esports", null, LocalDate.of(2027, 1, 16), null)),
                        List.of(),
                        List.of()),
                TODAY);
        Match played = matches.get(0);
        played.setStatus(MatchStatus.COMPLETED);
        played.setScore1(2);
        played.setScore2(0);

        LeaguepediaImportDto report = writer.apply(
                plan(
                        List.of(
                                match("m1", "G2 Esports", "Fnatic", LocalDate.of(2027, 2, 1), null),
                                match("m2", "G2 Esports", "Fnatic", LocalDate.of(2027, 1, 18), null)),
                        List.of(),
                        List.of()),
                TODAY);

        assertThat(report.matchesUpdated()).isEqualTo(1);
        assertThat(played.getDate()).isEqualTo(LocalDate.of(2027, 1, 15));
        assertThat(matches.get(1).getDate()).isEqualTo(LocalDate.of(2027, 1, 18));
        assertThat(matches.get(1).getTeam2()).isSameAs(fnc);
    }

    @Test
    void relieUnMatchSaisiALaMain() {
        Competition manual = new Competition("LEC", "LEC 2027 Winter", CompetitionType.REGIONAL_LEAGUE, "EMEA", 2027);
        store(competitions, manual, Competition::getId, Competition::setId);
        Match entered = new Match();
        entered.setCompetition(manual);
        entered.setDate(LocalDate.of(2027, 1, 15));
        entered.setTeam1(fnc);
        entered.setTeam2(g2);
        entered.setBestOf(BestOf.BO3);
        store(matches, entered, Match::getId, Match::setId);

        LeaguepediaImportDto report = writer.apply(
                plan(
                        List.of(match("m1", "G2 Esports", "Fnatic", LocalDate.of(2027, 1, 15), null)),
                        List.of(),
                        List.of()),
                TODAY);

        assertThat(report.competitionsCreated()).isZero();
        assertThat(report.matchesCreated()).isZero();
        assertThat(manual.getSourceKey()).isEqualTo(KEY);
        assertThat(entered.getSourceKey()).isEqualTo("leaguepedia:m1");
        assertThat(entered.getTime()).isEqualTo(LocalTime.of(17, 0));
        assertThat(matches).hasSize(1);
    }

    @Test
    void ignoreUneCompetitionHomonymeRelieeAUneAutrePage() {
        Competition other = new Competition("LEC", "LEC 2027 Winter", CompetitionType.REGIONAL_LEAGUE, "EMEA", 2027);
        other.setSourceKey("leaguepedia:autre");
        store(competitions, other, Competition::getId, Competition::setId);

        LeaguepediaImportDto report = writer.apply(
                plan(
                        List.of(match("m1", "G2 Esports", "Fnatic", LocalDate.of(2027, 1, 15), null)),
                        List.of(),
                        List.of()),
                TODAY);

        assertThat(report.warnings()).anyMatch(w -> w.contains("Competition ignoree"));
        assertThat(matches).isEmpty();
        assertThat(Objects.requireNonNull(competitions.get(0).getSourceKey())).isEqualTo("leaguepedia:autre");
        assertThat(report.competitions()).isEmpty();
    }

    @Test
    void ecritLeMercatoEnRemplacantLesTransfertsImportesDeLaSaison() {
        Player caps = player("Caps", g2, Position.MID, "leaguepedia:Caps", LocalDate.of(2018, 11, 1));
        SeasonPlan base = plan(
                List.of(match("m1", "G2 Esports", "Fnatic", LocalDate.of(2027, 1, 15), "Groupe A")),
                List.of(),
                List.of());
        SeasonPlan plan = new SeasonPlan(
                base.season(),
                base.competitions(),
                base.teams(),
                base.rosters(),
                base.departures(),
                List.of(
                        new TransferPlan(
                                "leaguepedia:transfer:Caps|G2 Esports|Fnatic|2026-11-20",
                                "Caps",
                                "Caps",
                                Position.MID,
                                "G2 Esports",
                                "Fnatic",
                                LocalDate.of(2026, 11, 20),
                                "LEC",
                                KEY),
                        new TransferPlan(
                                "leaguepedia:transfer:Rookie||Fnatic|2026-12-01",
                                "Rookie (Kim Min-su)",
                                "Rookie",
                                Position.TOP,
                                "Fnatic Academy",
                                "Fnatic",
                                LocalDate.of(2026, 12, 1),
                                "LEC",
                                null)));
        List<MercatoTransfer> saved = new ArrayList<>();
        when(transferRepository.save(any(MercatoTransfer.class))).thenAnswer(i -> {
            saved.add(i.getArgument(0));
            return i.getArgument(0);
        });

        LeaguepediaImportDto report = writer.apply(plan, TODAY);

        org.mockito.Mockito.verify(transferRepository).deleteImported(2027);
        assertThat(report.transfers()).isEqualTo(2);
        MercatoTransfer first = saved.get(0);
        assertThat(first.getPlayer()).isSameAs(caps);
        assertThat(first.getFromTeam()).isSameAs(g2);
        assertThat(first.getToTeam()).isSameAs(fnc);
        assertThat(first.getCompetition()).isNotNull();
        assertThat(first.getCompetition().getSourceKey()).isEqualTo(KEY);
        MercatoTransfer second = saved.get(1);
        // Equipe et joueur absents de la base : seul le nom Leaguepedia est garde, rien n'est cree.
        assertThat(second.getPlayer()).isNull();
        assertThat(second.getPlayerName()).isEqualTo("Rookie");
        assertThat(second.getFromTeam()).isNull();
        assertThat(second.getFromTeamName()).isEqualTo("Fnatic Academy");
        assertThat(second.getCompetition()).isNull();
        assertThat(teams).extracting(Team::getName).doesNotContain("Fnatic Academy");
    }

    private TeamName history(Team team, String name, LocalDate from, LocalDate to) {
        TeamName n = new TeamName();
        n.setId(ids.incrementAndGet());
        n.setTeam(team);
        n.setName(name);
        n.setValidFrom(from);
        n.setValidTo(to);
        teamNames.add(n);
        return n;
    }

    private SeasonPlan teamsOnly(TeamInfo... infos) {
        Map<String, TeamInfo> byName = new java.util.HashMap<>();
        for (TeamInfo i : infos) {
            byName.put(i.name(), i);
        }
        return new SeasonPlan(2027, List.of(), byName, List.of(), List.of(), List.of());
    }

    /** Cas reel (Keyd, CBLOL 2027) : retour a un nom deja porte, deux noms encore ouverts. */
    @Test
    void renommageVersUnAncienNomNeLeReinserePasDansLHistorique() {
        Team keyd = team("VKS", "Vivo Keyd Stars");
        history(keyd, "Keyd Team", null, LocalDate.of(2014, 2, 10));
        TeamName vks = history(keyd, "Vivo Keyd Stars", null, null);
        TeamName keydStars = history(keyd, "Keyd Stars", LocalDate.of(2014, 2, 11), LocalDate.of(2017, 10, 10));
        TeamName vivoKeyd = history(keyd, "Vivo Keyd", LocalDate.of(2017, 10, 11), null);

        LeaguepediaImportDto report = writer.apply(
                teamsOnly(new TeamInfo("Keyd Stars", "KEYD", "Brazil", Set.of("Vivo Keyd Stars", "VKS"))), TODAY);

        assertThat(report.teamsRenamed()).isEqualTo(1);
        assertThat(keyd.getName()).isEqualTo("Keyd Stars");
        assertThat(teamNames).filteredOn(n -> n.getTeam() == keyd).hasSize(4);
        assertThat(vks.getValidTo()).isEqualTo(TODAY.minusDays(1));
        assertThat(vivoKeyd.getValidTo()).isEqualTo(TODAY.minusDays(1));
        assertThat(keydStars.getValidTo()).isEqualTo(LocalDate.of(2017, 10, 10));
    }

    /** Cas reel (LOS, CBLOL 2027) : le nouveau nom est deja le nom actuel de l'historique. */
    @Test
    void renommageVersLeNomActuelDeLHistoriqueLeLaisseOuvert() {
        Team los = team("LOS", "LOS");
        history(los, "Los Grandes", LocalDate.of(2022, 11, 30), LocalDate.of(2023, 6, 5));
        TeamName current = history(los, "LØS", LocalDate.of(2023, 6, 6), null);

        LeaguepediaImportDto report =
                writer.apply(teamsOnly(new TeamInfo("LØS", "LOS", "Brazil", Set.of("LOS", "Los Grandes"))), TODAY);

        assertThat(report.teamsRenamed()).isEqualTo(1);
        assertThat(los.getName()).isEqualTo("LØS");
        assertThat(teamNames).filteredOn(n -> n.getTeam() == los).hasSize(2);
        assertThat(current.getValidTo()).isNull();
    }
}
