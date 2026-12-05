package com.sparkz.sparkz.skills;

import static org.assertj.core.api.Assertions.assertThat;

import com.sparkz.sparkz.profiles.LocalLoginConfig;
import com.sparkz.sparkz.profiles.ProfileRepository;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Two browser tabs: one switches the account to learn only (which removes teaching skills) while
 * the other adds a teaching skill. Whichever runs first, no teaching skill may be left behind.
 * These need real commits from two threads, so unlike the other skill tests this class is not
 * @Transactional; it puts demo user 1 back the way db/profile-skill-data.sql seeded it afterwards.
 */
@SpringBootTest(properties = "spring.sql.init.data-locations=classpath:db/profile-skill-data.sql")
@ActiveProfiles("test")
class UserSkillConcurrencyTests {
    private static final UUID USER_1 = UUID.fromString(LocalLoginConfig.DEMO_USER_1);
    private static final long CHESS = 4;

    @Autowired UserSkillService userSkillService;
    @Autowired ProfileRepository profileRepository;
    @Autowired JdbcClient db;
    @Autowired PlatformTransactionManager transactions;

    private final ExecutorService otherTab = Executors.newSingleThreadExecutor();

    @BeforeEach void teachAndLearnAccount() {
        db.sql("UPDATE profiles SET user_type = 'both' WHERE user_id = :id").param("id", USER_1).update();
    }

    @AfterEach void restoreSeededUser1() {
        otherTab.shutdownNow();
        db.sql("DELETE FROM user_skills WHERE user_id = :id AND NOT (skill_id = 1 AND skill_type = 'teach')")
            .param("id", USER_1).update();
        db.sql("UPDATE profiles SET user_type = NULL, account_status = 'active' WHERE user_id = :id")
            .param("id", USER_1).update();
    }

    /** What saving "learn only" on My Profile does to the database (ProfileService.updateOwnProfile). */
    private void switchToLearnOnly() {
        db.sql("UPDATE profiles SET user_type = 'student' WHERE user_id = :id").param("id", USER_1).update();
        profileRepository.removeSkillsNotUsedBy(USER_1, "student");
    }

    private List<String> teachingSkillsOfUser1() {
        return db.sql("SELECT CAST(skill_id AS VARCHAR) FROM user_skills WHERE user_id = :id AND skill_type = 'teach'")
            .param("id", USER_1).query(String.class).list();
    }

    private TransactionStatus begin() {
        return transactions.getTransaction(new DefaultTransactionDefinition());
    }

    @Test
    void anAddThatArrivesWhileTheSwitchIsSavingIsRefusedOnceTheSwitchCommits() throws Exception {
        TransactionStatus profileTab = begin();
        switchToLearnOnly(); // Not committed yet.

        Future<AddSkillResult> add = otherTab.submit(() -> userSkillService.addOwnSkill(USER_1, CHESS, "teach"));
        Thread.sleep(300);
        assertThat(add.isDone()).as("the add waits for the profile change").isFalse();

        transactions.commit(profileTab);
        assertThat(add.get(10, TimeUnit.SECONDS)).isEqualTo(AddSkillResult.NOT_ALLOWED_FOR_USER_TYPE);
        assertThat(teachingSkillsOfUser1()).isEmpty();
    }

    @Test
    void aSwitchThatArrivesWhileTheAddIsSavingStillRemovesTheNewSkill() throws Exception {
        TransactionStatus skillsTab = begin();
        assertThat(userSkillService.addOwnSkill(USER_1, CHESS, "teach")).isEqualTo(AddSkillResult.ADDED); // Not committed yet.

        Future<?> switchTab = otherTab.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(s -> switchToLearnOnly()));
        Thread.sleep(300);
        assertThat(switchTab.isDone()).as("the profile change waits for the add").isFalse();

        transactions.commit(skillsTab);
        switchTab.get(10, TimeUnit.SECONDS);
        assertThat(teachingSkillsOfUser1()).isEmpty();
    }
}
