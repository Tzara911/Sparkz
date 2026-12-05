package com.sparkz.sparkz.discovery;

import static com.sparkz.sparkz.discovery.AvailabilityWindow.InstantRange;

import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.*;
import java.util.*;

final class WeeklyOverlap {
    static Map<UUID, Double> minutes(
            JdbcClient db, UUID viewer, Collection<UUID> candidates, LocalDate date) {
        var ids = new HashSet<>(candidates);
        ids.add(viewer);
        Instant start = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        var window = new InstantRange(start, start.plus(Duration.ofDays(7)));
        Map<UUID, List<InstantRange>> schedules = new HashMap<>();
        db.sql(
                        """
select s.user_id,p.time_zone,s.day_of_week,s.start_time,s.end_time
from profile_available_slots s join profiles p on s.user_id=p.user_id where s.user_id in (:ids)
""")
                .param("ids", ids)
                .query(
                        rs -> {
                            String zone = rs.getString("time_zone");
                            if (zone == null) return;
                            ZoneId tz;
                            try {
                                tz = ZoneId.of(zone);
                            } catch (DateTimeException invalid) {
                                return;
                            }
                            var ranges =
                                    schedules.computeIfAbsent(
                                            rs.getObject("user_id", UUID.class),
                                            k -> new ArrayList<>());
                            expand(
                                    window,
                                    tz,
                                    rs.getInt("day_of_week"),
                                    rs.getObject("start_time", LocalTime.class),
                                    rs.getObject("end_time", LocalTime.class),
                                    ranges);
                        });
        schedules.replaceAll((id, ranges) -> union(ranges));
        Map<UUID, Double> result = new HashMap<>();
        if (schedules.containsKey(viewer))
            for (UUID id : candidates)
                if (schedules.containsKey(id))
                    result.put(id, overlap(schedules.get(viewer), schedules.get(id)));
        return result;
    }

    static void expand(
            InstantRange window,
            ZoneId zone,
            int weekday,
            LocalTime from,
            LocalTime until,
            List<InstantRange> out) {
        for (var part : window.splitAtTransitions(zone)) {
            var offset = zone.getRules().getOffset(part.start());
            for (var day = part.start().atOffset(offset).toLocalDate();
                    !day.isAfter(part.end().atOffset(offset).toLocalDate());
                    day = day.plusDays(1)) {
                if (day.getDayOfWeek().getValue() != weekday) continue;
                Instant a = day.atTime(from).toInstant(offset),
                        b = day.atTime(until).toInstant(offset);
                if (a.isBefore(part.start())) a = part.start();
                if (b.isAfter(part.end())) b = part.end();
                if (a.isBefore(b)) out.add(new InstantRange(a, b));
            }
        }
    }

    static List<InstantRange> union(List<InstantRange> ranges) {
        ranges.sort(Comparator.comparing(InstantRange::start));
        var merged = new ArrayList<InstantRange>();
        for (var r : ranges) {
            int last = merged.size() - 1;
            if (last < 0 || merged.get(last).end().isBefore(r.start())) merged.add(r);
            else if (merged.get(last).end().isBefore(r.end()))
                merged.set(last, new InstantRange(merged.get(last).start(), r.end()));
        }
        return merged;
    }

    static double overlap(List<InstantRange> left, List<InstantRange> right) {
        double seconds = 0;
        for (int i = 0, j = 0; i < left.size() && j < right.size(); ) {
            var a = left.get(i);
            var b = right.get(j);
            Instant start = a.start().isAfter(b.start()) ? a.start() : b.start();
            Instant end = a.end().isBefore(b.end()) ? a.end() : b.end();
            if (start.isBefore(end)) seconds += Duration.between(start, end).toNanos() / 1e9;
            if (a.end().isBefore(b.end())) i++;
            else j++;
        }
        return seconds / 60;
    }
}
