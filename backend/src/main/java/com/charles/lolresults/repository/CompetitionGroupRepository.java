package com.charles.lolresults.repository;

import com.charles.lolresults.domain.CompetitionGroup;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompetitionGroupRepository extends JpaRepository<CompetitionGroup, Long> {
    List<CompetitionGroup> findByCompetitionId(Long competitionId);
}
