package com.fairwayoracle.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.time.LocalDateTime;

/**
 * Player strokes-gained and driving stats.
 * Stub table — populated when SG stat API support is added later.
 */
@Entity
@Table(name = "player_stats",
       uniqueConstraints = @UniqueConstraint(columnNames = {"player_id", "season"}))
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PlayerStats {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private String playerId;

    @Column(name = "player_name", nullable = false)
    private String playerName;

    /** PGA Tour season year */
    private Integer season;

    // Driving
    @Column(name = "driving_distance")
    private Double drivingDistance;

    @Column(name = "driving_accuracy")
    private Double drivingAccuracy;

    // Greens in Regulation
    private Double gir;

    // Putting
    @Column(name = "putting_avg")
    private Double puttingAvg;

    // Scrambling
    private Double scrambling;

    // Strokes Gained
    @Column(name = "sg_total")
    private Double sgTotal;

    @Column(name = "sg_tee_to_green")
    private Double sgTeeToGreen;

    @Column(name = "sg_putting")
    private Double sgPutting;

    @Column(name = "sg_approach")
    private Double sgApproach;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt = LocalDateTime.now();
}
