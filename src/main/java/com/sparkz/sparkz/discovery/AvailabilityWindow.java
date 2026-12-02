package com.sparkz.sparkz.discovery;

import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A dated search window, projected onto recurring weekday slots in a profile's zone. */
final class AvailabilityWindow {
    private final List<InstantRange> ranges;

    private AvailabilityWindow(List<InstantRange> ranges) {
        this.ranges = ranges;
    }

    static AvailabilityWindow from(LocalDate date, LocalTime start, LocalTime end, String timeZone, Integer day) {
        if (date == null && start == null && end == null && timeZone == null) return null;
        if (date == null || start == null || end == null || timeZone == null || !start.isBefore(end))
            throw badRequest("Choose a date, a time zone, and a start time before the end time.");
        if (day != null) throw badRequest("Choose either a public weekday or a dated time range.");
        try {
            ZoneId zone = ZoneId.of(timeZone);
            InstantRange wholeDay = new InstantRange(date.atStartOfDay(zone).toInstant(),
                date.plusDays(1).atStartOfDay(zone).toInstant());
            List<InstantRange> ranges = new ArrayList<>();
            for (InstantRange part : wholeDay.splitAtTransitions(zone)) {
                ZoneOffset offset = zone.getRules().getOffset(part.start());
                Instant from = date.atTime(start).toInstant(offset);
                Instant until = date.atTime(end).toInstant(offset);
                Instant left = from.isAfter(part.start()) ? from : part.start();
                Instant right = until.isBefore(part.end()) ? until : part.end();
                if (left.isBefore(right)) ranges.add(new InstantRange(left, right));
            }
            if (ranges.isEmpty()) throw badRequest("That time range does not occur on this date in your time zone.");
            return new AvailabilityWindow(ranges);
        } catch (DateTimeException ex) {
            throw badRequest("Use a valid date and time zone.");
        }
    }

    List<LocalRange> inProfileZone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) return List.of();
        ZoneId zone;
        try {
            zone = ZoneId.of(timeZone);
        } catch (DateTimeException ex) {
            return List.of(); // Older profiles can contain an unrecognized zone.
        }
        List<LocalRange> local = new ArrayList<>();
        for (InstantRange range : ranges) {
            for (InstantRange part : range.splitAtTransitions(zone)) {
                ZoneOffset offset = zone.getRules().getOffset(part.start());
                local.add(new LocalRange(LocalDateTime.ofInstant(part.start(), offset),
                    LocalDateTime.ofInstant(part.end(), offset)));
            }
        }
        return local;
    }

    record LocalRange(LocalDateTime start, LocalDateTime end) {
        boolean overlaps(int weekday, LocalTime slotStart, LocalTime slotEnd) {
            LocalDate date = start.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.of(weekday)));
            return date.atTime(slotStart).isBefore(end) && date.atTime(slotEnd).isAfter(start);
        }
    }

    private record InstantRange(Instant start, Instant end) {
        // Within each piece, wall time advances continuously, including on DST transition days.
        List<InstantRange> splitAtTransitions(ZoneId zone) {
            List<InstantRange> parts = new ArrayList<>();
            Instant cursor = start;
            while (cursor.isBefore(end)) {
                var transition = zone.getRules().nextTransition(cursor);
                Instant next = transition != null && transition.getInstant().isBefore(end)
                    ? transition.getInstant() : end;
                parts.add(new InstantRange(cursor, next));
                cursor = next;
            }
            return parts;
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
