// Sparkz Group
// This file contains the basic actions for a user's own list of skills.

package com.sparkz.sparkz.skills;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.sparkz.sparkz.profiles.ProfileService;
import com.sparkz.sparkz.skills.UserSkillRepository.SkillOwner;


@Service
public class UserSkillService {

    private static final Set<String> VALID_SKILL_TYPES = Set.of("teach", "learn");

    private final UserSkillRepository userSkillRepository;
    private final SkillService skillService;

    public UserSkillService(UserSkillRepository userSkillRepository, SkillService skillService) {
        this.userSkillRepository = userSkillRepository;
        this.skillService = skillService;
    }

    public List<UserSkill> getOwnSkills(UUID userId) {
        return userSkillRepository.findByUserId(userId);
    }

    /** Transactional so the profile row stays locked (see lockOwner) until the skill is saved. */
    @Transactional
    public AddSkillResult addOwnSkill(UUID userId, Long skillId, String skillType) {
        if (!VALID_SKILL_TYPES.contains(skillType)) {
            return AddSkillResult.INVALID_SKILL_TYPE;
        }
        SkillOwner owner = activeOwner(userId);
        if (!allowedFor(owner.userType(), skillType)) {
            return AddSkillResult.NOT_ALLOWED_FOR_USER_TYPE;
        }
        if (!skillService.skillExists(skillId)) {
            return AddSkillResult.SKILL_NOT_FOUND;
        }
        userSkillRepository.add(userId, skillId, skillType);
        return AddSkillResult.ADDED;
    }

    @Transactional
    public void removeOwnSkill(UUID userId, Long skillId, String skillType) {
        activeOwner(userId);
        userSkillRepository.remove(userId, skillId, skillType);
    }

    /**
     * "teacher" (teach only) adds teaching skills, "student" (learn only) adds learning skills,
     * "both" adds either. Before onboarding the type is not chosen yet, so either is allowed.
     */
    static boolean allowedFor(String userType, String skillType) {
        if ("teacher".equals(userType)) return "teach".equals(skillType);
        if ("student".equals(userType)) return "learn".equals(skillType);
        return true;
    }

    /**
     * The user's type and status, locked for the rest of the transaction, if the profile exists and
     * is active. A deactivated account can't change its skills.
     */
    private SkillOwner activeOwner(UUID userId) {
        SkillOwner owner = userSkillRepository.lockOwner(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found."));
        if (!"active".equals(owner.accountStatus())) throw ProfileService.inactiveAccount();
        return owner;
    }
}
