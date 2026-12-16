package com.charles.lolresults.leaguepedia;

import static org.assertj.core.api.Assertions.assertThat;

import com.charles.lolresults.domain.Position;
import com.charles.lolresults.leaguepedia.LeaguepediaPlanner.Move;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** Rapprochement des mouvements RosterChanges (departs / arrivees) en transferts du mercato. */
class LeaguepediaMercatoTest {

    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = LocalDate.of(2027, 9, 30);
    private static final Set<String> TRACKED = Set.of("G2 Esports", "Fnatic", "T1", "Dplus Kia");
    private static final UnaryOperator<String> SAME = UnaryOperator.identity();

    private static Map<String, String> rc(String player, String team, String date, String direction, String roles) {
        return LeaguepediaPlannerTest.row(
                "Player",
                player,
                "Team",
                team,
                "Date_Sort",
                date + " 00:00:00",
                "Direction",
                direction,
                "Roles",
                roles);
    }

    private static List<Move> transfers(List<Map<String, String>> changes) {
        return LeaguepediaPlanner.transfers(FROM, TO, TRACKED, changes, SAME);
    }

    @Test
    void unDepartSuiviDUneArriveeEstUnTransfert() {
        List<Move> moves = transfers(List.of(
                rc("Caps", "G2 Esports", "2026-11-18", "Leave", "[Mid]"),
                rc("Caps", "Fnatic", "2026-11-20", "Join", "[Mid]")));

        assertThat(moves)
                .containsExactly(new Move("Caps", "G2 Esports", "Fnatic", LocalDate.of(2026, 11, 20), Position.MID));
    }

    @Test
    void lEquipeQuitteeHorsDesLiguesSuiviesEstGardee() {
        List<Move> moves = transfers(List.of(
                rc("Rookie", "Fnatic Academy", "2026-12-01", "Leave", "[Top]"),
                rc("Rookie", "Fnatic", "2026-12-01", "Join", "[Top]")));

        assertThat(moves)
                .extracting(Move::fromTeam, Move::toTeam)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Fnatic Academy", "Fnatic"));
    }

    @Test
    void arriveeAnnonceeAvantLeDepartDeLAncienneEquipe() {
        List<Move> moves = transfers(List.of(
                rc("Faker", "Fnatic", "2026-12-01", "Join", "[Mid]"),
                rc("Faker", "T1", "2026-12-03", "Leave", "[Mid]")));

        assertThat(moves).containsExactly(new Move("Faker", "T1", "Fnatic", LocalDate.of(2026, 12, 1), Position.MID));
    }

    @Test
    void uneProlongationNEstPasUnTransfert() {
        assertThat(transfers(List.of(
                        rc("Hans", "G2 Esports", "2026-11-25", "Leave", "[Bot]"),
                        rc("Hans", "G2 Esports", "2026-11-25", "Join", "[Bot]"))))
                .isEmpty();
    }

    @Test
    void unDepartSaisiDeuxFoisNeDonneQuUnTransfert() {
        // Cas reel (Lucid, decembre 2026) : depart annonce le 29/11, confirme le 03/12, arrivee le 04/12.
        List<Move> moves = transfers(List.of(
                rc("Lucid", "Dplus Kia", "2026-11-29", "Leave", "[Jungle]"),
                rc("Lucid", "Dplus Kia", "2026-12-03", "Leave", "[Jungle]"),
                rc("Lucid", "Kiwoom DRX", "2026-12-04", "Join", "[Jungle]")));

        assertThat(moves)
                .containsExactly(new Move("Lucid", "Dplus Kia", "Kiwoom DRX", LocalDate.of(2026, 12, 4), Position.JGL));
    }

    @Test
    void departSansArriveeEtArriveeSansDepart() {
        List<Move> moves = transfers(List.of(
                rc("Retired", "T1", "2026-11-10", "Leave", "[Support]"),
                rc("FreeAgent", "G2 Esports", "2026-12-10", "Join", "[Jungle]")));

        assertThat(moves)
                .containsExactly(
                        new Move("Retired", "T1", null, LocalDate.of(2026, 11, 10), Position.SUPP),
                        new Move("FreeAgent", null, "G2 Esports", LocalDate.of(2026, 12, 10), Position.JGL));
    }

    @Test
    void uneArriveeTropTardiveNEstPasRapprocheeDuDepart() {
        List<Move> moves = transfers(List.of(
                rc("Slow", "Fnatic", "2026-10-05", "Leave", "[Mid]"),
                rc("Slow", "G2 Esports", "2027-03-01", "Join", "[Mid]")));

        assertThat(moves).extracting(Move::fromTeam).containsExactly("Fnatic", null);
        assertThat(moves).extracting(Move::toTeam).containsExactly(null, "G2 Esports");
    }

    @Test
    void ignoreCoachsEquipesNonSuiviesEtHorsPeriode() {
        assertThat(transfers(List.of(
                        rc("Coach", "Fnatic", "2026-11-01", "Leave", "[Head Coach]"),
                        rc("Minor", "Team A", "2026-11-01", "Leave", "[Mid]"),
                        rc("Minor", "Team B", "2026-11-02", "Join", "[Mid]"),
                        rc("Old", "Fnatic", "2026-09-01", "Leave", "[Top]"))))
                .isEmpty();
    }

    @Test
    void lesDoublonsEtLaCasseDesEquipesSontNormalises() {
        List<Move> moves = transfers(List.of(
                rc("Caps", "g2 esports", "2026-11-18", "Leave", "[Mid]"),
                rc("Caps", "G2 Esports", "2026-11-18", "Leave", "[Mid]"),
                rc("Caps", "Fnatic", "2026-11-20", "Join", "[Mid]")));

        assertThat(moves).hasSize(1);
        assertThat(moves.get(0).fromTeam()).isEqualTo("G2 Esports");
    }

    @Test
    void liensResolusVersLaPageDuJoueur() {
        List<Move> moves = LeaguepediaPlanner.transfers(
                FROM,
                TO,
                TRACKED,
                List.of(
                        rc("caps", "G2 Esports", "2026-11-18", "Leave", "[Mid]"),
                        rc("Caps", "Fnatic", "2026-11-20", "Join", "[Mid]")),
                link -> "Caps");

        assertThat(moves).extracting(Move::page).containsExactly("Caps");
        assertThat(moves.get(0).fromTeam()).isEqualTo("G2 Esports");
    }
}
