package com.charles.lolresults.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.charles.lolresults.domain.Team;
import com.charles.lolresults.repository.TeamNameRepository;
import com.charles.lolresults.repository.TeamRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.CannotCreateTransactionException;

/** Codes HTTP et messages renvoyes pour les erreurs attendues, et absence de detail interne pour les pannes. */
@WebMvcTest(TeamController.class)
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private TeamRepository teamRepository;

    @MockBean
    private TeamNameRepository teamNameRepository;

    @Test
    void ressourceIntrouvable404() throws Exception {
        when(teamRepository.findById(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/teams/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Equipe introuvable : 99"));
    }

    @Test
    void identifiantNonNumerique400() throws Exception {
        mockMvc.perform(get("/api/teams/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Valeur invalide pour id : abc"));
    }

    @Test
    void corpsInvalideListeLesChamps400() throws Exception {
        mockMvc.perform(post("/api/teams")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"\",\"name\":\"G2 Esports\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("code")));
    }

    @Test
    void jsonMalForme400() throws Exception {
        mockMvc.perform(post("/api/teams")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{pas du json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void logoSansFichier400() throws Exception {
        mockMvc.perform(multipart("/api/teams/1/logo"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("file")));
    }

    @Test
    void logoVide400() throws Exception {
        when(teamRepository.findById(1L)).thenReturn(Optional.of(new Team("G2", "G2 Esports", "EMEA")));

        mockMvc.perform(multipart("/api/teams/1/logo").file(new MockMultipartFile("file", new byte[0])))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Fichier de logo vide"));
    }

    @Test
    void suppressionDUneEquipeEncoreUtilisee409SansDetailSql() throws Exception {
        doThrow(new DataIntegrityViolationException(
                        "could not execute statement [ERROR: update or delete on table \"team\" violates foreign key]"))
                .when(teamRepository)
                .deleteById(1L);

        mockMvc.perform(delete("/api/teams/1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(containsString("encore utilise")))
                .andExpect(content().string(not(containsString("foreign key"))));
    }

    @Test
    void baseIndisponible503() throws Exception {
        when(teamRepository.findAll()).thenThrow(new CannotCreateTransactionException("Connection refused"));

        mockMvc.perform(get("/api/teams"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value(containsString("Base de donnees indisponible")))
                .andExpect(content().string(not(containsString("Connection refused"))));
    }

    @Test
    void panneInattendue500GeneriqueSansTrace() throws Exception {
        when(teamRepository.save(any(Team.class))).thenThrow(new NullPointerException("secret interne"));

        mockMvc.perform(post("/api/teams")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"G2\",\"name\":\"G2 Esports\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value(containsString("Erreur interne")))
                .andExpect(content().string(not(containsString("secret interne"))))
                .andExpect(content().string(not(containsString("NullPointerException"))));
    }

    @Test
    void urlInconnueGarde404() throws Exception {
        mockMvc.perform(get("/api/nexiste-pas")).andExpect(status().isNotFound());
    }

    @Test
    void methodeNonSupporteeGarde405() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/teams/1"))
                .andExpect(status().isMethodNotAllowed());
    }
}
