package com.fairwayoracle.repository;

import com.fairwayoracle.entity.PlayerStats;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PlayerStatsRepository extends JpaRepository<PlayerStats, Long> {

    Optional<PlayerStats> findByPlayerIdAndSeason(String playerId, Integer season);
}
