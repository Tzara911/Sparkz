// Sparkz Group
// This file lets the application read the skills catalog in the database.

package com.sparkz.sparkz.skills;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;


@Repository("jdbcSkillRepository")
public class SkillRepository {

    private final JdbcClient jdbcClient;

    public SkillRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public List<Skill> findAll() {
        return jdbcClient
            .sql("SELECT skill_id, skill_name, description FROM skills ORDER BY skill_name")
            .query(Skill.class)
            .list();
    }

    public List<PopularSkill> findMostPopular(String skillType) {
        return jdbcClient.sql("""
                SELECT s.skill_id, s.skill_name, COUNT(*) AS user_count
                FROM user_skills us
                JOIN profiles p ON p.user_id = us.user_id
                JOIN skills s ON s.skill_id = us.skill_id
                WHERE us.skill_type = :skillType AND p.account_status = 'active'
                GROUP BY s.skill_id, s.skill_name
                ORDER BY user_count DESC, LOWER(s.skill_name), s.skill_id
                LIMIT 10
                """)
            .param("skillType", skillType)
            .query(PopularSkill.class)
            .list();
    }

    public boolean existsById(Long skillId) {
        Integer count =
            jdbcClient
                .sql("SELECT COUNT(*) FROM skills WHERE skill_id = :skillId")
                .param("skillId", skillId)
                .query(Integer.class)
                .single();
        return count > 0;
    }
}
