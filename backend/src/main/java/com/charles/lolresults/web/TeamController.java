package com.charles.lolresults.web;

import com.charles.lolresults.domain.Team;
import com.charles.lolresults.domain.TeamName;
import com.charles.lolresults.dto.TeamCreateDto;
import com.charles.lolresults.dto.TeamDto;
import com.charles.lolresults.dto.TeamNameDto;
import com.charles.lolresults.repository.TeamNameRepository;
import com.charles.lolresults.repository.TeamRepository;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/teams")
public class TeamController {

    private static final Logger LOG = LoggerFactory.getLogger(TeamController.class);
    private static final String TEAM_NOT_FOUND = "Equipe introuvable : ";

    private final TeamRepository teamRepository;
    private final TeamNameRepository teamNameRepository;

    public TeamController(TeamRepository teamRepository, TeamNameRepository teamNameRepository) {
        this.teamRepository = teamRepository;
        this.teamNameRepository = teamNameRepository;
    }

    @GetMapping
    public List<TeamDto> findAll() {
        return teamRepository.findAll().stream()
                .sorted(Comparator.comparing(Team::getName))
                .map(TeamDto::from)
                .toList();
    }

    @GetMapping("/{id}")
    public TeamDto findOne(@PathVariable Long id) {
        return teamRepository
                .findById(id)
                .map(TeamDto::from)
                .orElseThrow(() -> new EntityNotFoundException(TEAM_NOT_FOUND + id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TeamDto create(@Valid @RequestBody TeamCreateDto dto) {
        Team team = new Team(dto.code(), dto.name(), dto.region());
        return TeamDto.from(teamRepository.save(team));
    }

    @PutMapping("/{id}")
    public TeamDto update(@PathVariable Long id, @Valid @RequestBody TeamCreateDto dto) {
        Team team = teamRepository.findById(id).orElseThrow(() -> new EntityNotFoundException(TEAM_NOT_FOUND + id));
        team.setCode(dto.code());
        team.setName(dto.name());
        team.setRegion(dto.region());
        return TeamDto.from(teamRepository.save(team));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        teamRepository.deleteById(id);
    }

    /** Noms successifs de l'equipe, du plus ancien au nom actuel. */
    @GetMapping("/{id}/names")
    public List<TeamNameDto> names(@PathVariable Long id) {
        teamRepository.findById(id).orElseThrow(() -> new EntityNotFoundException(TEAM_NOT_FOUND + id));
        return teamNameRepository.findByTeamId(id).stream()
                .sorted(Comparator.comparing(TeamName::getValidFrom, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(TeamName::getValidTo, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(TeamNameDto::from)
                .toList();
    }

    @GetMapping("/{id}/logo")
    public ResponseEntity<byte[]> logo(@PathVariable Long id) {
        Team team = teamRepository.findById(id).orElseThrow(() -> new EntityNotFoundException(TEAM_NOT_FOUND + id));
        if (team.getLogo() == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().contentType(logoType(team)).body(team.getLogo());
    }

    /** Type enregistre avec le logo ; un type absent ou illisible (saisie manuelle en base) ne doit pas faire echouer l'affichage. */
    static MediaType logoType(Team team) {
        if (team.getLogoContentType() == null) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            return MediaType.parseMediaType(team.getLogoContentType());
        } catch (InvalidMediaTypeException e) {
            LOG.warn(
                    "Logo de l'equipe {} : type '{}' illisible, envoye sans type",
                    team.getId(),
                    team.getLogoContentType());
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    @PostMapping("/{id}/logo")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void uploadLogo(@PathVariable Long id, @RequestParam("file") MultipartFile file) throws IOException {
        Team team = teamRepository.findById(id).orElseThrow(() -> new EntityNotFoundException(TEAM_NOT_FOUND + id));
        if (file.isEmpty()) {
            throw new IllegalArgumentException("Fichier de logo vide");
        }
        team.setLogo(file.getBytes());
        team.setLogoContentType(file.getContentType());
        teamRepository.save(team);
    }
}
