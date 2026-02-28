package com.fairwayoracle.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Represents a PGA Tour tournament.
 *
 * tournId     = app internal slug, e.g. "masters", "usopen".
 *               Canonical key used by the frontend and all queries.
 * slashGolfId = SlashGolf/RapidAPI ID, e.g. "R2025016".
 *               Used only when calling the SlashGolf API. Null for TSV rows.
 *
 * Unique constraint: (tourn_id, year) — one row per tournament per season.
 */
@Entity
@Table(name = "tournaments",
       uniqueConstraints = @UniqueConstraint(columnNames = {"tourn_id", "year"}))
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Tournament {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** App slug, e.g. "masters", "genesis", "usopen". */
    @Column(name = "tourn_id", nullable = false)
    private String tournId;

    /** SlashGolf/RapidAPI ID, e.g. "R2025016". Null for TSV-sourced rows. */
    @Column(name = "slash_golf_id")
    private String slashGolfId;

    @Column(nullable = false)
    private String name;

    private Integer year;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "course_name")
    private String courseName;

    private String location;

    /** Whether the leaderboard has been fully ingested for this season. */
    @Column(name = "ingested", nullable = false)
    private boolean ingested = false;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();
}
