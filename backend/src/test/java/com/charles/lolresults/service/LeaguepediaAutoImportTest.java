package com.charles.lolresults.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.LeaguepediaUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class LeaguepediaAutoImportTest {

    private static final Clock DECEMBER = Clock.fixed(Instant.parse("2026-12-16T05:30:00Z"), ZoneId.of("Europe/Paris"));

    private final LeaguepediaImportService importService = mock(LeaguepediaImportService.class);
    private final LeaguepediaAutoImport job = new LeaguepediaAutoImport(importService, DECEMBER);

    @Test
    void saisonSuivanteAPartirDeNovembre() {
        assertThat(LeaguepediaAutoImport.seasonToImport(LocalDate.of(2026, 10, 31)))
                .isEqualTo(2026);
        assertThat(LeaguepediaAutoImport.seasonToImport(LocalDate.of(2026, 11, 1)))
                .isEqualTo(2027);
        assertThat(LeaguepediaAutoImport.seasonToImport(LocalDate.of(2027, 1, 10)))
                .isEqualTo(2027);
    }

    @Test
    void importeLaSaison2027EnDecembre2026() {
        when(importService.importSeason(2027))
                .thenReturn(new LeaguepediaImportDto(
                        2027, List.of("LEC 2027 Winter"), 0, 0, 0, 0, 0, 0, 0, 0, 3, List.of("conflit")));

        job.run();

        verify(importService).importSeason(2027);
    }

    @Test
    void unEchecEstTraceSansInterrompreLesImportsSuivants() {
        when(importService.importSeason(2027))
                .thenThrow(new LeaguepediaUnavailableException("Leaguepedia ne repond pas", null))
                .thenThrow(new IllegalStateException("Un import Leaguepedia est deja en cours"))
                .thenThrow(new NullPointerException("bug"));

        assertThatNoException().isThrownBy(job::run);
        assertThatNoException().isThrownBy(job::run);
        assertThatNoException().isThrownBy(job::run);
    }
}
