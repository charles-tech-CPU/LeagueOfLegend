package com.charles.lolresults.leaguepedia;

import com.charles.lolresults.domain.BestOf;
import com.charles.lolresults.domain.CompetitionSplit;
import com.charles.lolresults.domain.CompetitionType;
import com.charles.lolresults.domain.MatchPhase;
import com.charles.lolresults.domain.Position;
import com.charles.lolresults.domain.StageFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ce qu'un import de saison Leaguepedia ecrit en base : competitions (phases, groupes, matchs
 * du calendrier), equipes, effectifs et transferts du mercato. Les equipes y sont designees par leur nom Leaguepedia.
 */
public record SeasonPlan(
        int season,
        List<CompetitionPlan> competitions,
        Map<String, TeamInfo> teams,
        List<RosterEntry> rosters,
        List<Departure> departures,
        List<TransferPlan> transfers) {

    public record CompetitionPlan(
            String sourceKey,
            String code,
            String name,
            CompetitionType type,
            String region,
            int season,
            CompetitionSplit split,
            LocalDate start,
            LocalDate end,
            List<StagePlan> stages) {}

    /** groups : noms des poules dans l'ordre (vide si la phase n'en a pas). */
    public record StagePlan(
            String name,
            StageFormat format,
            BestOf bestOf,
            int teamCount,
            List<String> groups,
            List<MatchPlan> matches) {}

    /** team1 / team2 nuls : equipe pas encore connue (bracket a venir). group nul : pas de poule. */
    public record MatchPlan(
            String sourceKey,
            String team1,
            String team2,
            LocalDate date,
            LocalTime time,
            BestOf bestOf,
            String roundLabel,
            MatchPhase phase,
            String bracketSide,
            String group) {}

    /** Fiche Leaguepedia d'une equipe : code court, region, anciens noms (redirections). */
    public record TeamInfo(String name, String shortName, String region, Set<String> aliases) {}

    /** Un joueur de l'effectif d'une equipe, arrive a joinDate (nulle si inconnue). */
    public record RosterEntry(PlayerInfo player, String team, Position position, LocalDate joinDate) {}

    /** Un joueur parti de l'equipe le jour donne (sans equipe ensuite, sauf s'il apparait dans un effectif). */
    public record Departure(PlayerInfo player, String team, LocalDate date) {}

    /**
     * Transfert du mercato. fromTeam / toTeam : noms Leaguepedia (nul : sans equipe) ; league :
     * code de la ligue suivie concernee ; competition : sourceKey de la competition de la saison
     * concernee, nulle si son calendrier n'est pas encore publie.
     */
    public record TransferPlan(
            String sourceKey,
            String page,
            String pseudo,
            Position position,
            String fromTeam,
            String toTeam,
            LocalDate date,
            String league,
            String competition) {}

    /** page : page Leaguepedia du joueur ; names : tous ses noms connus (anciens pseudos, redirections). */
    public record PlayerInfo(String page, String pseudo, String nationality, Set<String> names) {

        public String sourceKey() {
            return LeaguepediaPlanner.SOURCE_PREFIX + page;
        }
    }
}
