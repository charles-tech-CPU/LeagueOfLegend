package com.charles.lolresults.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.LeaguepediaUnavailableException;
import com.charles.lolresults.service.LeaguepediaImportService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LeaguepediaImportController.class)
class LeaguepediaImportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private LeaguepediaImportService importService;

    @Test
    void importeUneSaison() throws Exception {
        when(importService.importSeason(2027))
                .thenReturn(new LeaguepediaImportDto(
                        2027, List.of("LEC 2027 Winter"), 1, 45, 0, 0, 0, 2, 7, 29, 12, List.of()));

        mockMvc.perform(post("/api/import/leaguepedia/2027"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.competitions[0]").value("LEC 2027 Winter"))
                .andExpect(jsonPath("$.matchesCreated").value(45));
    }

    @Test
    void leaguepediaIndisponible() throws Exception {
        when(importService.importSeason(2027))
                .thenThrow(new LeaguepediaUnavailableException("Leaguepedia ne repond pas", null));

        mockMvc.perform(post("/api/import/leaguepedia/2027"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void importDejaEnCours() throws Exception {
        when(importService.importSeason(2027)).thenThrow(new IllegalStateException("Un import est deja en cours"));

        mockMvc.perform(post("/api/import/leaguepedia/2027")).andExpect(status().isConflict());
    }
}
