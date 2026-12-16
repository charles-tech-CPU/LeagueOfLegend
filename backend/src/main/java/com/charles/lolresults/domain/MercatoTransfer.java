package com.charles.lolresults.domain;

import jakarta.persistence.*;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Transfert du mercato importe de Leaguepedia : un joueur quitte une equipe et/ou en rejoint
 * une autre. Joueur et equipes sont relies a la base quand ils y existent ; leur nom
 * Leaguepedia est toujours garde (equipe d'une ligue mineure, joueur pas encore importe...).
 */
@Entity
@Table(name = "mercato_transfer")
@Getter
@Setter
@NoArgsConstructor
public class MercatoTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Origine Leaguepedia du transfert, nulle pour une saisie manuelle. */
    @Column(name = "source_key", length = 500)
    private String sourceKey;

    @Column(nullable = false)
    private Integer season;

    @Column(name = "transfer_date", nullable = false)
    private LocalDate transferDate;

    @ManyToOne
    @JoinColumn(name = "player_id")
    private Player player;

    @Column(name = "player_name", nullable = false, length = 100)
    private String playerName;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Position position;

    /** Equipe quittee : nulle (et son nom aussi) si le joueur etait sans equipe. */
    @ManyToOne
    @JoinColumn(name = "from_team_id")
    private Team fromTeam;

    @Column(name = "from_team_name", length = 150)
    private String fromTeamName;

    /** Equipe rejointe : nulle (et son nom aussi) si le joueur se retrouve sans equipe. */
    @ManyToOne
    @JoinColumn(name = "to_team_id")
    private Team toTeam;

    @Column(name = "to_team_name", length = 150)
    private String toTeamName;

    /** Code de la ligue suivie concernee (ex: "LEC"). */
    @Column(nullable = false, length = 20)
    private String league;

    @ManyToOne
    @JoinColumn(name = "competition_id")
    private Competition competition;
}
