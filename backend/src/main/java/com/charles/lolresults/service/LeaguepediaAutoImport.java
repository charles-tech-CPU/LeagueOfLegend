package com.charles.lolresults.service;

import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.LeaguepediaUnavailableException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Month;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Import automatique, chaque jour, de la saison en cours depuis Leaguepedia : nouveaux
 * calendriers des qu'ils sont publies, horaires mis a jour, effectifs et mercato. A partir de
 * novembre, c'est la saison suivante (intersaison : mercato, puis premiers calendriers).
 * Meme import que le bouton de l'appli : rien de ce qui a ete saisi n'est ecrase.
 *
 * <p>Desactivable avec LEAGUEPEDIA_AUTO_IMPORT=false, heure reglable avec
 * LEAGUEPEDIA_AUTO_IMPORT_CRON (voir application.yml).
 */
@Component
@ConditionalOnProperty(name = "app.leaguepedia.auto-import.enabled", havingValue = "true")
public class LeaguepediaAutoImport {

    private static final Logger LOG = LoggerFactory.getLogger(LeaguepediaAutoImport.class);

    private final LeaguepediaImportService importService;
    private final Clock clock;

    @Autowired
    public LeaguepediaAutoImport(LeaguepediaImportService importService) {
        this(importService, Clock.systemDefaultZone());
    }

    LeaguepediaAutoImport(LeaguepediaImportService importService, Clock clock) {
        this.importService = importService;
        this.clock = clock;
    }

    /** Saison a suivre : l'annee en cours, la suivante a partir de novembre (apres les Worlds). */
    static int seasonToImport(LocalDate today) {
        return today.getMonthValue() >= Month.NOVEMBER.getValue() ? today.getYear() + 1 : today.getYear();
    }

    /** Ne leve jamais : un echec est trace et l'import sera retente au prochain passage. */
    @Scheduled(cron = "${app.leaguepedia.auto-import.cron}", zone = "Europe/Paris")
    public void run() {
        int season = seasonToImport(LocalDate.now(clock));
        LOG.info("Import automatique Leaguepedia de la saison {}", season);
        try {
            LeaguepediaImportDto r = importService.importSeason(season);
            LOG.info(
                    "Import automatique {} termine : {} competition(s) ({} creee(s)), {} match(s) ajoute(s), "
                            + "{} reprogramme(s), {} transfert(s) au mercato, {} avertissement(s)",
                    season,
                    r.competitions().size(),
                    r.competitionsCreated(),
                    r.matchesCreated(),
                    r.matchesUpdated(),
                    r.transfers(),
                    r.warnings().size());
            r.warnings().forEach(w -> LOG.warn("Import automatique {} : {}", season, w));
        } catch (LeaguepediaUnavailableException e) {
            LOG.warn("Import automatique {} reporte : {}", season, e.getMessage());
        } catch (IllegalStateException e) {
            LOG.info("Import automatique {} saute : {}", season, e.getMessage());
        } catch (RuntimeException e) {
            LOG.error("Import automatique {} en echec", season, e);
        }
    }
}
