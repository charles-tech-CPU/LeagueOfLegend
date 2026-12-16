package com.charles.lolresults.dto;

import com.charles.lolresults.domain.MercatoTransfer;
import com.charles.lolresults.domain.Position;
import com.charles.lolresults.domain.Team;
import java.time.LocalDate;

/**
 * Transfert du mercato. playerId / teamId / competitionId nuls : pas (encore) en base, seul le
 * nom Leaguepedia est connu. Equipe quittee ou rejointe nulle : le joueur etait ou se retrouve
 * sans equipe.
 */
public record MercatoTransferDto(
        Long id,
        LocalDate date,
        int season,
        Long playerId,
        String playerName,
        Position position,
        TeamRef from,
        TeamRef to,
        String league,
        Long competitionId,
        String competitionName) {

    /** Equipe d'un transfert : reliee a la base (id, code, logo) ou connue par son seul nom. */
    public record TeamRef(Long id, String code, String name, boolean hasLogo) {

        static TeamRef of(Team team, String sourceName) {
            if (team != null) {
                return new TeamRef(team.getId(), team.getCode(), team.getName(), team.getLogo() != null);
            }
            return sourceName == null ? null : new TeamRef(null, null, sourceName, false);
        }
    }

    public static MercatoTransferDto from(MercatoTransfer t) {
        return new MercatoTransferDto(
                t.getId(),
                t.getTransferDate(),
                t.getSeason(),
                t.getPlayer() == null ? null : t.getPlayer().getId(),
                t.getPlayer() == null ? t.getPlayerName() : t.getPlayer().getPseudo(),
                t.getPosition(),
                TeamRef.of(t.getFromTeam(), t.getFromTeamName()),
                TeamRef.of(t.getToTeam(), t.getToTeamName()),
                t.getLeague(),
                t.getCompetition() == null ? null : t.getCompetition().getId(),
                t.getCompetition() == null ? null : t.getCompetition().getName());
    }
}
