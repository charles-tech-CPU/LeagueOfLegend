package com.charles.lolresults.web;

import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.service.LeaguepediaImportService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Import d'une saison (championnats, calendrier, equipes, effectifs) depuis Leaguepedia. */
@RestController
@RequestMapping("/api/import/leaguepedia")
public class LeaguepediaImportController {

    private final LeaguepediaImportService importService;

    public LeaguepediaImportController(LeaguepediaImportService importService) {
        this.importService = importService;
    }

    @PostMapping("/{season}")
    public LeaguepediaImportDto importSeason(@PathVariable int season) {
        return importService.importSeason(season);
    }
}
