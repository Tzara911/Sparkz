package com.sparkz.sparkz.discovery;

import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityWindowTests {
    @Test void repeatedViewerHourIncludesBothOccurrencesButNotTheTimeBetweenThem() {
        var ranges = AvailabilityWindow.from(LocalDate.parse("2026-11-01"), LocalTime.parse("01:15"),
            LocalTime.parse("01:45"), "America/New_York", null).inProfileZone("UTC");
        assertThat(ranges).hasSize(2)
            .anyMatch(r -> r.overlaps(7, LocalTime.parse("05:20"), LocalTime.parse("05:30")))
            .anyMatch(r -> r.overlaps(7, LocalTime.parse("06:20"), LocalTime.parse("06:30")))
            .noneMatch(r -> r.overlaps(7, LocalTime.parse("05:45"), LocalTime.parse("06:15")));
    }

    @Test void skippedProfileHourCannotProduceAMatch() {
        var ranges = AvailabilityWindow.from(LocalDate.parse("2026-03-08"), LocalTime.parse("06:45"),
            LocalTime.parse("07:15"), "UTC", null).inProfileZone("America/New_York");
        assertThat(ranges).noneMatch(r -> r.overlaps(7, LocalTime.parse("02:10"), LocalTime.parse("02:50")))
            .anyMatch(r -> r.overlaps(7, LocalTime.parse("03:00"), LocalTime.parse("03:10")));
    }
}
