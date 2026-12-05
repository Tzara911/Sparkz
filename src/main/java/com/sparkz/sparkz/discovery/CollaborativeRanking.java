package com.sparkz.sparkz.discovery;

import java.util.*;

/** Overlap-weighted votes for novel skills. Remove each candidate's own ballot. */
final class CollaborativeRanking {
    static Map<UUID, Double> scores(
            Set<Long> viewer, Map<UUID, Set<Long>> preferences, Map<UUID, Set<Long>> offered) {
        Map<Long, Long> votes = new HashMap<>();
        Map<UUID, Long> ownSupport = new HashMap<>(), ownMass = new HashMap<>();
        long total = 0;
        for (var peer : preferences.entrySet()) {
            long similarity = peer.getValue().stream().filter(viewer::contains).count();
            if (similarity == 0) continue;
            for (long skill : peer.getValue()) {
                if (viewer.contains(skill)) continue;
                votes.merge(skill, similarity, Long::sum);
                total += similarity;
                ownMass.merge(peer.getKey(), similarity, Long::sum);
                if (offered.get(peer.getKey()).contains(skill))
                    ownSupport.merge(peer.getKey(), similarity, Long::sum);
            }
        }
        Map<UUID, Double> result = new HashMap<>();
        for (var candidate : offered.entrySet()) {
            UUID id = candidate.getKey();
            long support =
                    candidate.getValue().stream().mapToLong(s -> votes.getOrDefault(s, 0L)).sum()
                            - ownSupport.getOrDefault(id, 0L);
            long mass = total - ownMass.getOrDefault(id, 0L);
            result.put(id, mass == 0 ? 0 : (double) support / mass);
        }
        return result;
    }
}
