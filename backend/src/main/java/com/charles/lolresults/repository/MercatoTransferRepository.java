package com.charles.lolresults.repository;

import com.charles.lolresults.domain.MercatoTransfer;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MercatoTransferRepository extends JpaRepository<MercatoTransfer, Long> {

    List<MercatoTransfer> findBySeason(Integer season);

    long countByCompetitionId(Long competitionId);

    /** Saisons ayant des transferts, de la plus recente a la plus ancienne. */
    @Query("select distinct t.season from MercatoTransfer t order by t.season desc")
    List<Integer> findSeasons();

    /** Retire les transferts importes d'une saison, avant de les reecrire (les saisies manuelles restent). */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("delete from MercatoTransfer t where t.season = :season and t.sourceKey is not null")
    int deleteImported(@Param("season") Integer season);
}
