package com.charles.lolresults.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.charles.lolresults.domain.Position;
import com.charles.lolresults.dto.LeaguepediaImportDto;
import com.charles.lolresults.leaguepedia.LeaguepediaClient;
import com.charles.lolresults.leaguepedia.LeaguepediaPlannerTest;
import com.charles.lolresults.leaguepedia.SeasonPlan;
import com.charles.lolresults.leaguepedia.SeasonPlan.RosterEntry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LeaguepediaImportServiceTest {

    private static final String PAGE = "LEC/2027 Season/Winter Season";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneId.of("Europe/Paris"));

    private final LeaguepediaClient client = mock(LeaguepediaClient.class);
    private final LeaguepediaImportWriter writer = mock(LeaguepediaImportWriter.class);
    private final LeaguepediaImportService service = new LeaguepediaImportService(client, writer, CLOCK);

    private static Map<String, String> row(String... kv) {
        return LeaguepediaPlannerTest.row(kv);
    }

    @Test
    void construitLePlanDepuisLeaguepedia() {
        when(client.query(eq("Tournaments"), anyString(), anyString()))
                .thenReturn(List.of(row(
                        "Name",
                        "LEC 2027 Winter",
                        "OverviewPage",
                        PAGE,
                        "League",
                        "LoL EMEA Championship",
                        "Region",
                        "EMEA",
                        "DateStart",
                        "2027-01-15",
                        "Year",
                        "2027",
                        "IsOfficial",
                        "1",
                        "IsQualifier",
                        "0",
                        "IsPlayoffs",
                        "0")));
        when(client.queryIn(eq("MatchSchedule"), anyString(), anyString(), anyCollection(), isNull()))
                .thenReturn(List.of(LeaguepediaPlannerTest.match(
                        PAGE, "m1", "G2 Esports", "Fnatic", "2027-01-15 16:00:00", "Week 1", "3")));
        when(client.queryIn(eq("Teams"), anyString(), anyString(), anyCollection(), isNull()))
                .thenReturn(List.of(row("OverviewPage", "G2 Esports", "Short", "G2", "Region", "EMEA")));
        when(client.queryIn(eq("TeamRedirects"), anyString(), anyString(), anyCollection(), isNull()))
                .thenReturn(List.of(row("AllName", "G2", "Target", "G2 Esports")));
        when(client.queryIn(eq("TournamentPlayers"), anyString(), anyString(), anyCollection(), isNull()))
                .thenReturn(List.of(row("Team", "G2 Esports", "Link", "caps", "Role", "Mid")));
        when(client.queryIn(eq("Players"), anyString(), eq("Team"), anyCollection(), anyString()))
                .thenReturn(List.of(row(
                        "OverviewPage", "Vladi", "ID", "Vladi", "Team", "Fnatic", "Role", "Mid", "Country", "Greece")));
        when(client.queryIn(eq("RosterChanges"), anyString(), anyString(), anyCollection(), anyString()))
                .thenReturn(List.of(row(
                        "Player",
                        "Upset",
                        "Team",
                        "Fnatic",
                        "Date_Sort",
                        "2026-11-20 00:00:00",
                        "Direction",
                        "Leave",
                        "Roles",
                        "['Bot']")));
        when(client.queryIn(eq("PlayerRedirects"), anyString(), eq("AllName"), anyCollection(), isNull()))
                .thenReturn(List.of(row("AllName", "caps", "OverviewPage", "Caps")));
        when(client.queryIn(eq("Players"), anyString(), eq("OverviewPage"), anyCollection(), isNull()))
                .thenReturn(List.of(row("OverviewPage", "Caps", "ID", "Caps", "NationalityPrimary", "Denmark")));
        when(client.queryIn(eq("PlayerRedirects"), anyString(), eq("OverviewPage"), anyCollection(), isNull()))
                .thenReturn(List.of(row("AllName", "Craps", "OverviewPage", "Caps")));

        SeasonPlan plan = service.plan(2027);

        assertThat(plan.competitions()).hasSize(1);
        assertThat(plan.teams().get("G2 Esports").shortName()).isEqualTo("G2");
        assertThat(plan.teams().get("Fnatic").shortName()).isNull();
        assertThat(plan.rosters())
                .extracting(RosterEntry::position)
                .containsExactlyInAnyOrder(Position.MID, Position.MID);
        RosterEntry caps = plan.rosters().stream()
                .filter(r -> r.player().page().equals("Caps"))
                .findFirst()
                .orElseThrow();
        assertThat(caps.player().nationality()).isEqualTo("DK");
        assertThat(caps.player().names()).contains("Caps", "Craps");
        assertThat(caps.player().sourceKey()).isEqualTo("leaguepedia:Caps");
        assertThat(plan.departures()).hasSize(1);
        assertThat(plan.departures().get(0).player().pseudo()).isEqualTo("Upset");
    }

    @Test
    void mercatoSuiviAvantLaSortieDuCalendrier() {
        // Saison 2027 sans calendrier publie : le mercato suit les equipes de la LCK 2026.
        when(client.query(eq("Tournaments"), anyString(), anyString()))
                .thenReturn(List.of(row(
                        "Name", "LCK 2026 Rounds 1-2",
                        "OverviewPage", "LCK/2026 Season/Rounds 1-2",
                        "League", "LoL Champions Korea",
                        "Region", "Korea",
                        "DateStart", "2026-04-01",
                        "Year", "2026",
                        "IsOfficial", "1",
                        "IsQualifier", "0",
                        "IsPlayoffs", "0")));
        when(client.queryIn(
                        eq("MatchSchedule"), eq("OverviewPage,Team1,Team2"), anyString(), anyCollection(), isNull()))
                .thenReturn(
                        List.of(row("OverviewPage", "LCK/2026 Season/Rounds 1-2", "Team1", "T1", "Team2", "Gen.G")));
        when(client.queryIn(eq("RosterChanges"), anyString(), eq("Team"), anyCollection(), anyString()))
                .thenReturn(List.of(row(
                        "Player",
                        "Faker",
                        "Team",
                        "T1",
                        "Date_Sort",
                        "2026-12-03 00:00:00",
                        "Direction",
                        "Leave",
                        "Roles",
                        "[Mid]")));
        when(client.queryIn(eq("RosterChanges"), anyString(), eq("Player"), anyCollection(), anyString()))
                .thenReturn(List.of(row(
                        "Player",
                        "Faker",
                        "Team",
                        "Dplus KIA",
                        "Date_Sort",
                        "2026-12-05 00:00:00",
                        "Direction",
                        "Join",
                        "Roles",
                        "[Mid]")));

        SeasonPlan plan = service.plan(2027);

        assertThat(plan.competitions()).isEmpty();
        assertThat(plan.rosters()).isEmpty();
        assertThat(plan.transfers()).hasSize(1);
        SeasonPlan.TransferPlan t = plan.transfers().get(0);
        assertThat(t.pseudo()).isEqualTo("Faker");
        assertThat(t.fromTeam()).isEqualTo("T1");
        assertThat(t.toTeam()).isEqualTo("Dplus KIA");
        assertThat(t.date()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(t.league()).isEqualTo("LCK");
        assertThat(t.competition()).isNull();
    }

    @Test
    void saisonSansCalendrierPublie() {
        when(client.query(eq("Tournaments"), anyString(), anyString())).thenReturn(List.of());
        LeaguepediaImportDto empty = new LeaguepediaImportDto(2027, List.of(), 0, 0, 0, 0, 0, 0, 0, 0, 0, List.of());
        when(writer.apply(any(SeasonPlan.class), eq(LocalDate.of(2026, 12, 13))))
                .thenReturn(empty);

        assertThat(service.importSeason(2027)).isSameAs(empty);
    }

    @Test
    void saisonHorsLimites() {
        assertThatThrownBy(() -> service.importSeason(2029)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.importSeason(2010)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(client);
    }
}
