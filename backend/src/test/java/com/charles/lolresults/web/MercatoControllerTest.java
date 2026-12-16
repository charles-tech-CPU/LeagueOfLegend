package com.charles.lolresults.web;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.charles.lolresults.domain.MercatoTransfer;
import com.charles.lolresults.domain.Position;
import com.charles.lolresults.domain.Team;
import com.charles.lolresults.repository.MercatoTransferRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(MercatoController.class)
class MercatoControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private MercatoTransferRepository transferRepository;

    private static MercatoTransfer transfer(String player, String league, LocalDate date, Team to, String toName) {
        MercatoTransfer t = new MercatoTransfer();
        t.setSeason(2027);
        t.setPlayerName(player);
        t.setLeague(league);
        t.setTransferDate(date);
        t.setPosition(Position.MID);
        t.setFromTeamName("Fnatic Academy");
        t.setToTeam(to);
        t.setToTeamName(toName);
        return t;
    }

    @Test
    void transfertsDeLaSaisonDuPlusRecentAuPlusAncien() throws Exception {
        Team fnc = new Team("FNC", "Fnatic", "EMEA");
        fnc.setId(3L);
        when(transferRepository.findBySeason(2027))
                .thenReturn(List.of(
                        transfer("Caps", "LEC", LocalDate.of(2026, 11, 20), fnc, "Fnatic"),
                        transfer("Faker", "LCK", LocalDate.of(2026, 12, 1), null, null)));

        mockMvc.perform(get("/api/transfers").param("season", "2027"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].playerName").value("Faker"))
                .andExpect(jsonPath("$[0].to").doesNotExist())
                .andExpect(jsonPath("$[1].to.id").value(3))
                .andExpect(jsonPath("$[1].to.code").value("FNC"))
                .andExpect(jsonPath("$[1].from.id").doesNotExist())
                .andExpect(jsonPath("$[1].from.name").value("Fnatic Academy"));
    }

    @Test
    void filtreParLigue() throws Exception {
        when(transferRepository.findBySeason(2027))
                .thenReturn(List.of(
                        transfer("Caps", "LEC", LocalDate.of(2026, 11, 20), null, "Fnatic"),
                        transfer("Faker", "LCK", LocalDate.of(2026, 12, 1), null, null)));

        mockMvc.perform(get("/api/transfers").param("season", "2027").param("league", "lec"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].playerName").value("Caps"));
    }

    @Test
    void saisonObligatoire() throws Exception {
        mockMvc.perform(get("/api/transfers"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void saisonsDisponibles() throws Exception {
        when(transferRepository.findSeasons()).thenReturn(List.of(2027, 2026));

        mockMvc.perform(get("/api/transfers/seasons"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value(2027));
    }
}
