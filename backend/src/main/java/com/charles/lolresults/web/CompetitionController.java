package com.charles.lolresults.web;

import com.charles.lolresults.domain.Competition;
import com.charles.lolresults.domain.MatchStatus;
import com.charles.lolresults.dto.CompetitionCreateDto;
import com.charles.lolresults.dto.CompetitionDto;
import com.charles.lolresults.dto.SeasonDto;
import com.charles.lolresults.dto.TeamCompetitionDto;
import com.charles.lolresults.repository.CompetitionRepository;
import com.charles.lolresults.repository.CompetitionStageRepository;
import com.charles.lolresults.repository.MatchRepository;
import com.charles.lolresults.repository.MercatoTransferRepository;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/competitions")
public class CompetitionController {

    /** Saison la plus recente d'abord, puis split dans l'ordre de l'annee (evenements ponctuels a la fin), puis code. */
    private static final Comparator<Competition> DISPLAY_ORDER = Comparator.comparing(Competition::getSeason)
            .reversed()
            .thenComparing(Competition::getSplit, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Competition::getCode);

    private final CompetitionRepository competitionRepository;
    private final MatchRepository matchRepository;
    private final CompetitionStageRepository stageRepository;
    private final MercatoTransferRepository transferRepository;

    public CompetitionController(
            CompetitionRepository competitionRepository,
            MatchRepository matchRepository,
            CompetitionStageRepository stageRepository,
            MercatoTransferRepository transferRepository) {
        this.competitionRepository = competitionRepository;
        this.matchRepository = matchRepository;
        this.stageRepository = stageRepository;
        this.transferRepository = transferRepository;
    }

    /**
     * GET /api/competitions (toutes) ou GET /api/competitions?season=2013 : avec season,
     * chaque competition porte aussi son avancement (nombre de matchs et de matchs joues).
     */
    @GetMapping
    public List<CompetitionDto> findAll(@RequestParam(required = false) Integer season) {
        if (season == null) {
            return competitionRepository.findAll().stream()
                    .sorted(DISPLAY_ORDER)
                    .map(CompetitionDto::from)
                    .toList();
        }
        Map<Long, long[]> counts = new HashMap<>();
        for (Object[] row : matchRepository.countBySeason(season, MatchStatus.COMPLETED)) {
            counts.put((Long) row[0], new long[] {((Number) row[1]).longValue(), ((Number) row[2]).longValue()});
        }
        return competitionRepository.findBySeason(season).stream()
                .sorted(DISPLAY_ORDER)
                .map(c -> {
                    long[] count = counts.getOrDefault(c.getId(), new long[2]);
                    return CompetitionDto.from(c, count[0], count[1]);
                })
                .toList();
    }

    /** Saisons disponibles, de la plus recente a la plus ancienne. */
    @GetMapping("/seasons")
    public List<SeasonDto> seasons() {
        return competitionRepository.countBySeason().stream()
                .map(row -> new SeasonDto((Integer) row[0], ((Number) row[1]).longValue()))
                .toList();
    }

    /**
     * Competitions jouees par une equipe, de la plus recente a la plus ancienne, avec les dates
     * de son premier et de son dernier match : pour saisir un passage sans chercher les dates.
     */
    @GetMapping("/played-by/{teamId}")
    public List<TeamCompetitionDto> playedBy(@PathVariable Long teamId) {
        Map<Long, LocalDate[]> spans = new HashMap<>();
        for (Object[] row : matchRepository.competitionSpansByTeam(teamId)) {
            spans.put((Long) row[0], new LocalDate[] {(LocalDate) row[1], (LocalDate) row[2]});
        }
        return competitionRepository.findAllById(spans.keySet()).stream()
                .map(c -> {
                    LocalDate[] span = spans.get(c.getId());
                    return new TeamCompetitionDto(
                            c.getId(), c.getCode(), c.getName(), c.getSeason(), c.getSplit(), span[0], span[1]);
                })
                .sorted(Comparator.comparing(TeamCompetitionDto::firstMatchDate, Comparator.reverseOrder())
                        .thenComparing(TeamCompetitionDto::code))
                .toList();
    }

    @GetMapping("/{id}")
    public CompetitionDto findOne(@PathVariable Long id) {
        return CompetitionDto.from(findCompetition(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CompetitionDto create(@Valid @RequestBody CompetitionCreateDto dto) {
        Competition competition = new Competition(dto.code(), dto.name(), dto.type(), dto.region(), dto.season());
        applyCalendar(competition, dto);
        return CompetitionDto.from(competitionRepository.save(competition));
    }

    @PutMapping("/{id}")
    public CompetitionDto update(@PathVariable Long id, @Valid @RequestBody CompetitionCreateDto dto) {
        Competition competition = findCompetition(id);
        competition.setCode(dto.code());
        competition.setName(dto.name());
        competition.setType(dto.type());
        competition.setRegion(dto.region());
        competition.setSeason(dto.season());
        applyCalendar(competition, dto);
        return CompetitionDto.from(competitionRepository.save(competition));
    }

    /**
     * Supprime une competition vide (creee par erreur...). En base, ses matchs (et leurs games,
     * stats, bans), ses phases et ses groupes partiraient en cascade, et ses transferts du mercato
     * perdraient leur lien : la suppression est donc refusee (409) tant que quoi que ce soit y est
     * rattache. Les classements et statistiques sont calcules a partir des matchs : aucun match,
     * aucun classement. Les groupes sans match (restes d'une phase supprimee, invisibles dans
     * l'appli) ne bloquent pas : ils partent avec la competition.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable Long id) {
        Competition competition = findCompetition(id);
        List<String> blockers = new ArrayList<>();
        addBlocker(blockers, matchRepository.countByCompetitionId(id), "match", "matchs");
        addBlocker(blockers, stageRepository.countByCompetitionId(id), "phase", "phases");
        addBlocker(
                blockers, transferRepository.countByCompetitionId(id), "transfert du mercato", "transferts du mercato");
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Suppression impossible : la competition " + competition.getName()
                    + " contient encore " + enumerate(blockers)
                    + ". Seule une competition sans aucun contenu peut etre supprimee.");
        }
        competitionRepository.delete(competition);
    }

    /** "a", "a et b", "a, b et c". */
    private static String enumerate(List<String> items) {
        if (items.size() == 1) {
            return items.get(0);
        }
        return String.join(", ", items.subList(0, items.size() - 1)) + " et " + items.get(items.size() - 1);
    }

    private static void addBlocker(List<String> blockers, long count, String singular, String plural) {
        if (count > 0) {
            blockers.add(count + " " + (count == 1 ? singular : plural));
        }
    }

    private static void applyCalendar(Competition competition, CompetitionCreateDto dto) {
        competition.setSplit(dto.split());
        if (dto.startDate() != null && dto.endDate() != null && dto.endDate().isBefore(dto.startDate())) {
            throw new IllegalArgumentException("La date de fin doit etre posterieure a la date de debut");
        }
        competition.setStartDate(dto.startDate());
        competition.setEndDate(dto.endDate());
    }

    private Competition findCompetition(Long id) {
        return competitionRepository
                .findById(id)
                .orElseThrow(() -> new EntityNotFoundException("Competition introuvable : " + id));
    }
}
