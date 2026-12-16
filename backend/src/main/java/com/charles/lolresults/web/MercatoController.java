package com.charles.lolresults.web;

import com.charles.lolresults.domain.MercatoTransfer;
import com.charles.lolresults.dto.MercatoTransferDto;
import com.charles.lolresults.repository.MercatoTransferRepository;
import java.util.Comparator;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Mercato : transferts des ligues suivies, importes de Leaguepedia avec la saison. */
@RestController
@RequestMapping("/api/transfers")
public class MercatoController {

    private final MercatoTransferRepository transferRepository;

    public MercatoController(MercatoTransferRepository transferRepository) {
        this.transferRepository = transferRepository;
    }

    /** GET /api/transfers?season=2027 (&league=LEC) : du plus recent au plus ancien. */
    @GetMapping
    public List<MercatoTransferDto> find(@RequestParam int season, @RequestParam(required = false) String league) {
        return transferRepository.findBySeason(season).stream()
                .filter(t -> league == null || league.isBlank() || league.equalsIgnoreCase(t.getLeague()))
                .sorted(Comparator.comparing(MercatoTransfer::getTransferDate)
                        .reversed()
                        .thenComparing(MercatoTransfer::getPlayerName, String.CASE_INSENSITIVE_ORDER))
                .map(MercatoTransferDto::from)
                .toList();
    }

    /** Saisons ayant des transferts, de la plus recente a la plus ancienne. */
    @GetMapping("/seasons")
    public List<Integer> seasons() {
        return transferRepository.findSeasons();
    }
}
