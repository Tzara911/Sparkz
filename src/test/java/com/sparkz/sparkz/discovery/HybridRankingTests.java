package com.sparkz.sparkz.discovery;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

class HybridRankingTests {
    private final HybridRanking engine =
            new HybridRanking(
                    List.of(.35, .35, .20, .10), List.of(.15, .35, .40, .10), 3.5, 5, 120);

    @Test
    void contributionsAndSensitivity() {
        var shortSlot = engine.score(engine.student, 1, 1, 5.0, 5, 60.0, 0);
        var longSlot = engine.score(engine.student, 1, 1, null, 0, 90.0, 0);
        assertThat(shortSlot.rating()).isEqualTo(.8125);
        assertThat(shortSlot.total()).isCloseTo(.734375, within(1e-8));
        assertThat(longSlot.total()).isCloseTo(.71875, within(1e-8));
        assertThat(
                        engine.score(
                                        new HybridRanking.Weights(.35, .30, .25, .10),
                                        1,
                                        1,
                                        5.0,
                                        5,
                                        60.0,
                                        0)
                                .total())
                .isLessThan(
                        engine.score(
                                        new HybridRanking.Weights(.35, .30, .25, .10),
                                        1,
                                        1,
                                        null,
                                        0,
                                        90.0,
                                        0)
                                .total());
        assertThat(engine.score(engine.teacher, 0, 0, null, 0, null, 0).total())
                .isEqualTo(.35 * .625);
        assertThat(engine.score(engine.teacher, 0, 0, null, 0, 240.0, 0).availability()).isOne();
    }

    @Test
    void twoOffsetsAndDuplicateSlotsAreCountedOncePerRealMinute() {
        for (var date : List.of(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 3, 8))) {
            var start = date.atStartOfDay(ZoneOffset.UTC).toInstant();
            var window = new AvailabilityWindow.InstantRange(start, start.plus(Duration.ofDays(7)));
            var ranges = new ArrayList<AvailabilityWindow.InstantRange>();
            for (int i = 0; i < 2; i++)
                WeeklyOverlap.expand(
                        window,
                        ZoneId.of("America/New_York"),
                        7,
                        LocalTime.of(1, 0),
                        LocalTime.of(3, 0),
                        ranges);
            var merged = WeeklyOverlap.union(ranges);
            assertThat(WeeklyOverlap.overlap(List.of(window), merged))
                    .isEqualTo(date.getMonthValue() == 11 ? 180 : 60);
        }
    }

    @Test
    void selfVotesAndDisplayPopulationAreIndependent() {
        UUID a = new UUID(0, 1), b = new UUID(0, 2);
        var peers = Map.of(a, Set.of(1L, 2L), b, Set.of(1L, 3L));
        var offered = Map.of(a, Set.of(2L, 3L), b, Set.of(3L));
        assertThat(CollaborativeRanking.scores(Set.of(1L), peers, offered))
                .containsEntry(a, 1.0)
                .containsEntry(b, 0.0);
        assertThat(CollaborativeRanking.scores(Set.of(), peers, offered).values())
                .containsOnly(0.0);
    }

    @Test
    void mondayInTokyoIntersectsSundayInChicago() {
        Instant start = Instant.parse("2026-12-06T00:00:00Z");
        var window = new AvailabilityWindow.InstantRange(start, start.plus(Duration.ofDays(7)));
        var tokyo = new ArrayList<AvailabilityWindow.InstantRange>();
        var chicago = new ArrayList<AvailabilityWindow.InstantRange>();
        WeeklyOverlap.expand(window, ZoneId.of("Asia/Tokyo"), 1,
                LocalTime.of(8, 0), LocalTime.of(9, 0), tokyo);
        WeeklyOverlap.expand(window, ZoneId.of("America/Chicago"), 7,
                LocalTime.of(17, 30), LocalTime.of(18, 30), chicago);
        assertThat(WeeklyOverlap.overlap(WeeklyOverlap.union(tokyo), WeeklyOverlap.union(chicago))).isEqualTo(30);
    }
}
