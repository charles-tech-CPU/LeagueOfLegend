package com.charles.lolresults.dto;

import java.util.List;

/**
 * Bilan d'un import de saison Leaguepedia.
 *
 * @param competitions competitions importees (creees ou completees), par nom
 * @param warnings ce qui a ete laisse de cote (conflit avec une saisie manuelle...)
 */
public record LeaguepediaImportDto(
        int season,
        List<String> competitions,
        int competitionsCreated,
        int matchesCreated,
        int matchesUpdated,
        int teamsCreated,
        int teamsRenamed,
        int playersCreated,
        int playerMoves,
        int playerDepartures,
        List<String> warnings) {}
