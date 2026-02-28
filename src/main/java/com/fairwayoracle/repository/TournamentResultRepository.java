package com.fairwayoracle.repository;

import com.fairwayoracle.entity.TournamentResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TournamentResultRepository extends JpaRepository<TournamentResult, Long> {

    List<TournamentResult> findByTournIdOrderByPositionAsc(String tournId);

    boolean existsByTournIdAndYearAndPlayerName(String tournId, Integer year, String playerName);

    /** Recent results for a player across all tournaments, newest first */
    List<TournamentResult> findByPlayerNameIgnoreCaseOrderByYearDesc(String playerName);

    /** All results at a specific tournament across all years — used for history calculation */
    List<TournamentResult> findByTournIdOrderByYearDesc(String tournId);

    /** Distinct player names for a specific tournament + year — used for field filtering */
    @Query("SELECT DISTINCT r.playerName FROM TournamentResult r WHERE r.tournId = :tournId AND r.year = :year")
    List<String> findPlayerNamesByTournIdAndYear(@Param("tournId") String tournId, @Param("year") Integer year);

    /**
     * Bulk fetch: last N results for a set of player names, newest first.
     * Used to compute form scores for all players in one query.
     */
    @Query("SELECT r FROM TournamentResult r WHERE r.playerName IN :names ORDER BY r.year DESC")
    List<TournamentResult> findRecentByPlayerNames(@Param("names") List<String> playerNames);
}
