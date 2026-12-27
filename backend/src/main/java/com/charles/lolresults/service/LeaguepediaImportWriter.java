package com.charles.lolresults.service;

import com.charles.lolresults.domain.Competition;
import com.charles.lolresults.domain.CompetitionGroup;
import com.charles.lolresults.domain.CompetitionStage;
import com.charles.lolresults.domain.Match;
import com.charles.lolresults.domain.MatchStatus;
import com.charles.lolresults.domain.MercatoTransfer;
import com.charles.lolresults.domain.Player;
import com.charles.lolresults.domain.PlayerStint;
import com.charles.lolresults.domain.StageFormat;
import com.charles.lolresults.domain.Team;
import com.charles.lolresults.domain.TeamName;
import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ecrit un {@link SeasonPlan} en base, en une transaction. N'ajoute que ce qui manque et
 * n'ecrase jamais une saisie : un match deja joue (ou avec un score) n'est plus modifie, une
 * competition homonyme saisie a la main est reprise telle quelle.
 */
@Service
public class LeaguepediaImportWriter {

    private static final Pattern NON_ALNUM = Pattern.compile("[^A-Za-z0-9]+");

    private final CompetitionRepository competitionRepository;
    private final CompetitionStageRepository stageRepository;
    private final CompetitionGroupRepository groupRepository;
    private final MatchRepository matchRepository;
    private final TeamRepository teamRepository;
    private final TeamNameRepository teamNameRepository;
    private final PlayerRepository playerRepository;
    private final PlayerStintRepository stintRepository;
    private final MercatoTransferRepository transferRepository;

    public LeaguepediaImportWriter(
            CompetitionRepository competitionRepository,
            CompetitionStageRepository stageRepository,
            CompetitionGroupRepository groupRepository,
            MatchRepository matchRepository,
            TeamRepository teamRepository,
            TeamNameRepository teamNameRepository,
            PlayerRepository playerRepository,
            PlayerStintRepository stintRepository,
            MercatoTransferRepository transferRepository) {
        this.competitionRepository = competitionRepository;
        this.stageRepository = stageRepository;
        this.groupRepository = groupRepository;
        this.matchRepository = matchRepository;
        this.teamRepository = teamRepository;
        this.teamNameRepository = teamNameRepository;
        this.playerRepository = playerRepository;
        this.stintRepository = stintRepository;
        this.transferRepository = transferRepository;
    }

    /** Compteurs du bilan, remplis au fil de l'ecriture. */
    private static final class Report {
        final List<String> competitions = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        int competitionsCreated;
        int matchesCreated;
        int matchesUpdated;
        int teamsCreated;
        int teamsRenamed;
        int playersCreated;
        int playerMoves;
        int playerDepartures;
        int transfers;
    }

    @Transactional
    public LeaguepediaImportDto apply(SeasonPlan plan, LocalDate today) {
        Report report = new Report();
        Map<String, Team> teams = resolveTeams(plan.teams(), today, report);
        for (CompetitionPlan c : plan.competitions()) {
            writeCompetition(c, teams, report);
        }
        writeRosters(plan, teams, today, report);
        writeTransfers(plan, teams, report);
        return new LeaguepediaImportDto(
                plan.season(),
                report.competitions,
                report.competitionsCreated,
                report.matchesCreated,
                report.matchesUpdated,
                report.teamsCreated,
                report.teamsRenamed,
                report.playersCreated,
                report.playerMoves,
                report.playerDepartures,
                report.transfers,
                report.warnings);
    }

    // ---------------------------------------------------------------------------------------
    // Equipes
    // ---------------------------------------------------------------------------------------

    /**
     * Equipe en base de chaque nom Leaguepedia : meme nom, sinon un ancien nom (l'equipe est
     * alors renommee, l'ancien nom passe dans l'historique), sinon meme code court ; a defaut,
     * l'equipe est creee.
     */
    private Map<String, Team> resolveTeams(Map<String, TeamInfo> infos, LocalDate today, Report report) {
        List<Team> all = new ArrayList<>(teamRepository.findAll());
        all.sort((a, b) -> Long.compare(a.getId(), b.getId()));
        Map<String, Team> byName = new HashMap<>();
        Map<String, Team> byCode = new HashMap<>();
        for (Team t : all) {
            byName.putIfAbsent(lower(t.getName()), t);
            byCode.putIfAbsent(t.getCode(), t);
        }
        Map<String, Team> resolved = new HashMap<>();
        for (TeamInfo info : infos.values().stream()
                .sorted((a, b) -> a.name().compareTo(b.name()))
                .toList()) {
            Team team = byName.get(lower(info.name()));
            if (team == null) {
                team = info.aliases().stream()
                        .map(a -> byName.get(lower(a)))
                        .filter(Objects::nonNull)
                        .findFirst()
                        .map(old -> rename(old, info, today, report))
                        .orElse(null);
            }
            if (team == null && info.shortName() != null) {
                team = byCode.get(code(info.shortName()));
            }
            if (team == null) {
                String code = freeCode(info, byCode.keySet());
                team = teamRepository.save(new Team(
                        code,
                        LeaguepediaPlanner.truncate(info.name(), 100),
                        info.region() == null ? null : LeaguepediaPlanner.truncate(info.region(), 50)));
                byCode.put(code, team);
                byName.put(lower(team.getName()), team);
                report.teamsCreated++;
            }
            resolved.put(info.name(), team);
        }
        return resolved;
    }

    /**
     * Renomme l'equipe et tient son historique a jour. L'historique n'a qu'une ligne par nom
     * (contrainte unique equipe + nom) : un nom deja porte (retour a un ancien nom, ex: Vivo Keyd
     * Stars -> Keyd Stars) ou deja note comme nom actuel (ex: LOS -> LØS) n'est jamais reinsere,
     * sinon toute la transaction de l'import echouerait.
     */
    private Team rename(Team team, TeamInfo info, LocalDate today, Report report) {
        String oldName = team.getName();
        String newName = LeaguepediaPlanner.truncate(info.name(), 100);
        LocalDate lastDay = today.minusDays(1);
        List<TeamName> history = teamNameRepository.findByTeamId(team.getId());
        boolean hadCurrent = history.stream().anyMatch(h -> h.getValidTo() == null);
        // Tous les noms encore ouverts se terminent la veille, sauf le nouveau s'il y figure deja.
        for (TeamName h : history) {
            if (h.getValidTo() == null && !newName.equals(h.getName())) {
                h.setValidTo(
                        h.getValidFrom() != null && lastDay.isBefore(h.getValidFrom()) ? h.getValidFrom() : lastDay);
                teamNameRepository.save(h);
            }
        }
        if (!hadCurrent && !oldName.equals(newName) && !hasName(history, oldName)) {
            teamNameRepository.save(teamName(team, oldName, team.getCode(), null, lastDay));
        }
        if (!hasName(history, newName)) {
            teamNameRepository.save(teamName(team, newName, info.shortName(), today, null));
        }
        team.setName(newName);
        report.teamsRenamed++;
        report.warnings.add("Equipe renommee : " + oldName + " -> " + newName);
        return teamRepository.save(team);
    }

    private static boolean hasName(List<TeamName> history, String name) {
        return history.stream().anyMatch(h -> name.equals(h.getName()));
    }

    private static TeamName teamName(Team team, String name, String shortName, LocalDate from, LocalDate to) {
        TeamName h = new TeamName();
        h.setTeam(team);
        h.setName(name);
        h.setShortName(shortName == null ? null : LeaguepediaPlanner.truncate(shortName, 20));
        h.setValidFrom(from);
        h.setValidTo(to);
        return h;
    }

    private static String freeCode(TeamInfo info, Set<String> taken) {
        String base = info.shortName() != null ? code(info.shortName()) : initials(info.name());
        if (!taken.contains(base)) {
            return base;
        }
        for (int n = 2; ; n++) {
            String candidate = LeaguepediaPlanner.truncate(base, 18) + n;
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
    }

    private static String code(String shortName) {
        return LeaguepediaPlanner.truncate(shortName.trim().toUpperCase(Locale.ROOT), 20);
    }

    private static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String word : NON_ALNUM.split(name)) {
            if (!word.isEmpty()) {
                sb.append(word.charAt(0));
            }
        }
        String code = sb.toString().toUpperCase(Locale.ROOT);
        return LeaguepediaPlanner.truncate(code.isEmpty() ? "TEAM" : code, 20);
    }

    // ---------------------------------------------------------------------------------------
    // Competitions, phases, matchs
    // ---------------------------------------------------------------------------------------

    private void writeCompetition(CompetitionPlan plan, Map<String, Team> teams, Report report) {
        Competition competition =
                competitionRepository.findBySourceKey(plan.sourceKey()).orElse(null);
        if (competition == null) {
            Optional<Competition> homonym = competitionRepository.findByName(plan.name());
            if (homonym.isPresent() && homonym.get().getSourceKey() != null) {
                report.warnings.add("Competition ignoree : \"" + plan.name()
                        + "\" existe deja, reliee a une autre page Leaguepedia");
                return;
            }
            competition = homonym.orElse(null);
        }
        if (competition == null) {
            competition = new Competition(plan.code(), plan.name(), plan.type(), plan.region(), plan.season());
            competition.setSplit(plan.split());
            report.competitionsCreated++;
        }
        competition.setSourceKey(plan.sourceKey());
        if (plan.start() != null
                && (competition.getStartDate() == null || plan.start().isBefore(competition.getStartDate()))) {
            competition.setStartDate(plan.start());
        }
        if (plan.end() != null
                && (competition.getEndDate() == null || plan.end().isAfter(competition.getEndDate()))) {
            competition.setEndDate(plan.end());
        }
        competition = competitionRepository.save(competition);
        report.competitions.add(competition.getName());

        List<CompetitionStage> stages = competition.getId() == null
                ? new ArrayList<>()
                : new ArrayList<>(stageRepository.findByCompetitionIdOrderByPosition(competition.getId()));
        Map<String, CompetitionGroup> groups = new HashMap<>();
        if (competition.getId() != null) {
            groupRepository.findByCompetitionId(competition.getId()).forEach(g -> groups.put(g.getName(), g));
        }
        List<Match> existing = competition.getId() == null
                ? new ArrayList<>()
                : new ArrayList<>(matchRepository.findByCompetitionIdOrderByDateAscTimeAsc(competition.getId()));
        for (StagePlan s : plan.stages()) {
            CompetitionStage stage = stage(competition, stages, s);
            for (String name : s.groups()) {
                Competition owner = competition;
                groups.computeIfAbsent(name, n -> groupRepository.save(new CompetitionGroup(owner, n)));
            }
            for (MatchPlan m : s.matches()) {
                writeMatch(competition, stage, m, groups, teams, existing, report);
            }
        }
    }

    private CompetitionStage stage(Competition competition, List<CompetitionStage> stages, StagePlan plan) {
        for (CompetitionStage s : stages) {
            if (s.getName().equals(plan.name())) {
                boolean changed = false;
                if (s.getFormat() == StageFormat.OTHER && plan.format() != StageFormat.OTHER) {
                    s.setFormat(plan.format());
                    changed = true;
                }
                if (s.getTeamCount() == null || plan.teamCount() > s.getTeamCount()) {
                    s.setTeamCount(plan.teamCount());
                    changed = true;
                }
                return changed ? stageRepository.save(s) : s;
            }
        }
        int position =
                stages.stream().mapToInt(CompetitionStage::getPosition).max().orElse(0) + 1;
        CompetitionStage stage = new CompetitionStage(competition, position, plan.name(), plan.format(), plan.bestOf());
        stage.setTeamCount(plan.teamCount());
        stage.setGroupCount(plan.groups().isEmpty() ? 1 : plan.groups().size());
        stage = stageRepository.save(stage);
        stages.add(stage);
        return stage;
    }

    private void writeMatch(
            Competition competition,
            CompetitionStage stage,
            MatchPlan plan,
            Map<String, CompetitionGroup> groups,
            Map<String, Team> teams,
            List<Match> existing,
            Report report) {
        Team team1 = plan.team1() == null ? null : teams.get(plan.team1());
        Team team2 = plan.team2() == null ? null : teams.get(plan.team2());
        Match match = matchRepository.findBySourceKey(plan.sourceKey()).orElse(null);
        if (match == null) {
            match = sameMatchEnteredByHand(existing, plan, team1, team2);
            if (match != null) {
                match.setSourceKey(plan.sourceKey());
                matchRepository.save(match);
            }
        }
        if (match != null) {
            if (updateSchedule(match, plan, team1, team2)) {
                matchRepository.save(match);
                report.matchesUpdated++;
            }
            return;
        }
        match = new Match();
        match.setCompetition(competition);
        match.setStage(stage);
        match.setGroup(plan.group() == null ? null : groups.get(plan.group()));
        match.setRoundLabel(plan.roundLabel());
        match.setDate(plan.date());
        match.setTime(plan.time());
        match.setBestOf(plan.bestOf());
        match.setTeam1(team1);
        match.setTeam2(team2 != null && team2.equals(team1) ? null : team2);
        match.setStatus(MatchStatus.SCHEDULED);
        match.setPhase(plan.phase());
        match.setBracketSide(plan.bracketSide());
        match.setSourceKey(plan.sourceKey());
        existing.add(matchRepository.save(match));
        report.matchesCreated++;
    }

    /** Un match saisi a la main avant l'import : meme jour, memes equipes, pas encore relie. */
    private static Match sameMatchEnteredByHand(List<Match> existing, MatchPlan plan, Team team1, Team team2) {
        if (team1 == null || team2 == null) {
            return null;
        }
        Set<Long> pair = Set.of(team1.getId(), team2.getId());
        return existing.stream()
                .filter(m -> m.getSourceKey() == null && plan.date().equals(m.getDate()))
                .filter(m -> m.getTeam1() != null && m.getTeam2() != null)
                .filter(m -> pair.equals(
                        new HashSet<>(List.of(m.getTeam1().getId(), m.getTeam2().getId()))))
                .findFirst()
                .orElse(null);
    }

    /**
     * Un match pas encore joue suit Leaguepedia (report, changement d'horaire) et recoit ses
     * equipes une fois connues ; un match joue ou avec un score n'est plus touche.
     */
    private static boolean updateSchedule(Match match, MatchPlan plan, Team team1, Team team2) {
        if (match.getStatus() != MatchStatus.SCHEDULED || match.getScore1() != null) {
            return false;
        }
        boolean changed = false;
        if (!plan.date().equals(match.getDate())) {
            match.setDate(plan.date());
            changed = true;
        }
        if (plan.time() != null && !plan.time().equals(match.getTime())) {
            match.setTime(plan.time());
            changed = true;
        }
        if (plan.bestOf() != match.getBestOf()) {
            match.setBestOf(plan.bestOf());
            changed = true;
        }
        if (match.getTeam1() == null && team1 != null && !team1.equals(match.getTeam2())) {
            match.setTeam1(team1);
            changed = true;
        }
        if (match.getTeam2() == null && team2 != null && !team2.equals(match.getTeam1())) {
            match.setTeam2(team2);
            changed = true;
        }
        return changed;
    }

    // ---------------------------------------------------------------------------------------
    // Mercato
    // ---------------------------------------------------------------------------------------

    /**
     * Remplace les transferts importes de la saison par ceux du plan : ils sont recalcules a
     * chaque import (un depart deja connu peut trouver son arrivee). Joueur, equipes et
     * competition sont relies a la base quand ils y sont, sans jamais rien creer.
     */
    private void writeTransfers(SeasonPlan plan, Map<String, Team> teams, Report report) {
        transferRepository.deleteImported(plan.season());
        if (plan.transfers().isEmpty()) {
            return;
        }
        Map<String, Team> byName = new HashMap<>();
        for (Team t : teamRepository.findAll()) {
            byName.putIfAbsent(lower(t.getName()), t);
        }
        teams.forEach((name, team) -> byName.put(lower(name), team));
        Map<String, Player> players = new HashMap<>();
        for (Player p : playerRepository.findAll()) {
            if (p.getSourceKey() != null) {
                players.put(p.getSourceKey(), p);
            }
        }
        Map<String, Optional<Competition>> competitions = new HashMap<>();
        for (TransferPlan t : plan.transfers()) {
            MercatoTransfer transfer = new MercatoTransfer();
            transfer.setSourceKey(t.sourceKey());
            transfer.setSeason(plan.season());
            transfer.setTransferDate(t.date());
            transfer.setPlayer(players.get(LeaguepediaPlanner.SOURCE_PREFIX + t.page()));
            transfer.setPlayerName(LeaguepediaPlanner.truncate(t.pseudo(), 100));
            transfer.setPosition(t.position());
            transfer.setFromTeam(t.fromTeam() == null ? null : byName.get(lower(t.fromTeam())));
            transfer.setFromTeamName(t.fromTeam() == null ? null : LeaguepediaPlanner.truncate(t.fromTeam(), 150));
            transfer.setToTeam(t.toTeam() == null ? null : byName.get(lower(t.toTeam())));
            transfer.setToTeamName(t.toTeam() == null ? null : LeaguepediaPlanner.truncate(t.toTeam(), 150));
            transfer.setLeague(LeaguepediaPlanner.truncate(t.league(), 20));
            if (t.competition() != null) {
                transfer.setCompetition(competitions
                        .computeIfAbsent(t.competition(), competitionRepository::findBySourceKey)
                        .orElse(null));
            }
            transferRepository.save(transfer);
            report.transfers++;
        }
    }

    // ---------------------------------------------------------------------------------------
    // Effectifs
    // ---------------------------------------------------------------------------------------

    private void writeRosters(SeasonPlan plan, Map<String, Team> teams, LocalDate today, Report report) {
        Map<String, Player> bySourceKey = new HashMap<>();
        Map<String, List<Player>> unlinkedByPseudo = new HashMap<>();
        for (Player p : playerRepository.findAll()) {
            if (p.getSourceKey() != null) {
                bySourceKey.put(p.getSourceKey(), p);
            } else {
                unlinkedByPseudo
                        .computeIfAbsent(lower(p.getPseudo()), k -> new ArrayList<>())
                        .add(p);
            }
        }
        PlayerIndex index = new PlayerIndex(bySourceKey, unlinkedByPseudo);

        Set<Long> placed = new HashSet<>();
        for (RosterEntry entry : plan.rosters()) {
            Team team = teams.get(entry.team());
            if (team == null) {
                continue;
            }
            Player player = index.find(entry.player());
            if (player == null) {
                player =
                        new Player(team, entry.player().pseudo(), entry.player().nationality(), entry.position());
                player.setSourceKey(entry.player().sourceKey());
                player = playerRepository.save(player);
                stintRepository.save(new PlayerStint(player, team, entry.position(), entry.joinDate(), null));
                index.add(player);
                report.playersCreated++;
            } else {
                index.link(player, entry.player());
                if (moveTo(player, team, entry, today)) {
                    report.playerMoves++;
                }
            }
            placed.add(player.getId());
        }

        for (Departure d : plan.departures()) {
            Team team = teams.get(d.team());
            Player player = index.find(d.player());
            if (team == null || player == null || placed.contains(player.getId())) {
                continue;
            }
            PlayerStint current = stintRepository
                    .findByPlayerIdAndEndDateIsNull(player.getId())
                    .orElse(null);
            if (current == null || !current.getTeam().getId().equals(team.getId())) {
                continue;
            }
            current.setEndDate(lastDay(current, d.date()));
            stintRepository.save(current);
            player.setTeam(null);
            playerRepository.save(player);
            report.playerDepartures++;
        }
    }

    /**
     * Place le joueur dans l'equipe au poste donne : son passage en cours se termine la veille de
     * son arrivee et un nouveau commence. Rien a faire s'il y est deja a ce poste.
     */
    private boolean moveTo(Player player, Team team, RosterEntry entry, LocalDate today) {
        PlayerStint current =
                stintRepository.findByPlayerIdAndEndDateIsNull(player.getId()).orElse(null);
        if (current != null
                && current.getTeam().getId().equals(team.getId())
                && current.getPosition() == entry.position()) {
            if (player.getTeam() == null || !player.getTeam().getId().equals(team.getId())) {
                player.setTeam(team);
                playerRepository.save(player);
            }
            return false;
        }
        LocalDate arrival = entry.joinDate() != null ? entry.joinDate() : today;
        LocalDate start = entry.joinDate();
        if (current != null) {
            current.setEndDate(lastDay(current, arrival));
            // Un seul passage en cours par joueur (index unique) : la cloture part avant l'insertion.
            stintRepository.saveAndFlush(current);
            start = arrival;
        }
        stintRepository.save(new PlayerStint(player, team, entry.position(), start, null));
        player.setTeam(team);
        player.setPosition(entry.position());
        playerRepository.save(player);
        return true;
    }

    /** Veille du changement, sans jamais finir avant le debut du passage. */
    private static LocalDate lastDay(PlayerStint stint, LocalDate change) {
        LocalDate end = change.minusDays(1);
        return stint.getStartDate() != null && end.isBefore(stint.getStartDate()) ? stint.getStartDate() : end;
    }

    /** Joueurs en base : relies a Leaguepedia (source_key), ou saisis a la main (par pseudo). */
    private final class PlayerIndex {
        private final Map<String, Player> bySourceKey;
        private final Map<String, List<Player>> unlinkedByPseudo;

        PlayerIndex(Map<String, Player> bySourceKey, Map<String, List<Player>> unlinkedByPseudo) {
            this.bySourceKey = bySourceKey;
            this.unlinkedByPseudo = unlinkedByPseudo;
        }

        /** Par page Leaguepedia (y compris ses anciens noms), sinon par pseudo s'il n'y a qu'un candidat. */
        Player find(PlayerInfo info) {
            for (String name : info.names()) {
                Player p = bySourceKey.get(LeaguepediaPlanner.SOURCE_PREFIX + name);
                if (p != null) {
                    return p;
                }
            }
            Set<Player> candidates = new HashSet<>();
            for (String name : info.names()) {
                candidates.addAll(unlinkedByPseudo.getOrDefault(lower(name), List.of()));
            }
            return candidates.size() == 1 ? candidates.iterator().next() : null;
        }

        void add(Player player) {
            bySourceKey.put(player.getSourceKey(), player);
        }

        /** Relie un joueur saisi a la main, complete sa nationalite et suit son changement de pseudo. */
        void link(Player player, PlayerInfo info) {
            boolean changed = false;
            if (player.getSourceKey() == null && !bySourceKey.containsKey(info.sourceKey())) {
                player.setSourceKey(info.sourceKey());
                unlinkedByPseudo
                        .getOrDefault(lower(player.getPseudo()), new ArrayList<>())
                        .remove(player);
                bySourceKey.put(info.sourceKey(), player);
                changed = true;
            } else if (info.sourceKey().equals(player.getSourceKey())
                    && !info.pseudo().equals(player.getPseudo())) {
                player.setPseudo(info.pseudo());
                changed = true;
            }
            if (player.getNationality() == null && info.nationality() != null) {
                player.setNationality(info.nationality());
                changed = true;
            }
            if (changed) {
                playerRepository.save(player);
            }
        }
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
