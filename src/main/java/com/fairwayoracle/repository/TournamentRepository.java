package com.fairwayoracle.repository;

import com.fairwayoracle.entity.Tournament;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TournamentRepository extends JpaRepository<Tournament, Long> {

    /** Find by app slug + year, e.g. ("masters", 2025) */
    Optional<Tournament> findByTournIdAndYear(String tournId, Integer year);

    /** Find by SlashGolf API ID for leaderboard fetching */
    Optional<Tournament> findBySlashGolfId(String slashGolfId);

    List<Tournament> findByYearAndIngestedFalse(Integer year);

    List<Tournament> findByYearOrderByStartDateAsc(Integer year);
}
