package com.sparkz.sparkz.discovery;

import com.sparkz.sparkz.discovery.DiscoveryService.Person;
import com.sparkz.sparkz.discovery.DiscoveryService.Skill;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class CollaborativeRanking {
    private CollaborativeRanking() {}

    static Map<UUID, Long> scores(List<Person> eligible, List<Skill> viewerSkills) {
        Set<Skill> preferences = Set.copyOf(viewerSkills);
        Map<Skill, Long> votes = new HashMap<>();
        Map<UUID, Long> selfVotes = new HashMap<>();
        for (Person peer : eligible) {
            Set<Skill> peerSkills = Set.copyOf(peer.skills());
            long similarity = peerSkills.stream().filter(preferences::contains).count();
            if (similarity == 0) continue;

            for (Skill preference : peerSkills) {
                if (preferences.contains(preference)) continue;
                Skill partnerSkill = preference.oppositeRole();
                votes.merge(partnerSkill, similarity, Long::sum);
                // A peer can both teach and learn a skill. Exclude their own vote for their profile.
                if (peerSkills.contains(partnerSkill)) {
                    selfVotes.merge(peer.userId(), similarity, Long::sum);
                }
            }
        }

        Map<UUID, Long> scores = new HashMap<>();
        for (Person candidate : eligible) {
            long support = candidate.skills().stream().mapToLong(skill -> votes.getOrDefault(skill, 0L)).sum();
            scores.put(candidate.userId(), support - selfVotes.getOrDefault(candidate.userId(), 0L));
        }
        return scores;
    }
}
