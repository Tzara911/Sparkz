// Sparkz Group
// This file lists the possible outcomes of trying to add a skill to a user's own list.

package com.sparkz.sparkz.skills;


public enum AddSkillResult {
    ADDED,
    INVALID_SKILL_TYPE,
    NOT_ALLOWED_FOR_USER_TYPE,
    SKILL_NOT_FOUND
}
