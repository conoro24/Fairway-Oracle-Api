package com.fairwayoracle.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

/**
 * One player's result in a single tournament-year.
 * tournId is the app slug (e.g. "masters") — consistent across TSV and SlashGolf sources.
 * Unique constraint: (tourn_id, year, player_name) so the same player can appear
 * in the same tournament across different seasons.
 */
@Entity
@Table(name = "tournament_results",
       uniqueConstraints = @UniqueConstraint(columnNames = {"tourn_id", "year", "player_name"}))
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TournamentResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** App slug matching Tournament.tournId, e.g. "masters". */
    @Column(name = "tourn_id", nullable = false)
    private String tournId;

    private Integer year;

    /** Human-readable tournament name, e.g. "Farmers Insurance Open" */
    @Column(name = "tournament_name")
    private String tournamentName;

    /** SlashGolf player ID */
    @Column(name = "player_id")
    private String playerId;

    @Column(name = "player_name", nullable = false)
    private String playerName;

    /** Finishing position (1 = win). Null for WD/DQ. */
    private Integer position;

    /** Raw position string from API, e.g. "T5", "WD", "CUT" */
    @Column(name = "position_display")
    private String positionDisplay;

    /** Total score relative to par (negative = under par) */
    @Column(name = "total_score")
    private Integer totalScore;

    private Integer round1;
    private Integer round2;
    private Integer round3;
    private Integer round4;

    /** Fedex points earned */
    @Column(name = "fedex_points")
    private Double fedexPoints;

    /** Prize money in USD */
    private Double earnings;
}
