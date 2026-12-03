package com.sparkz.sparkz.blocked;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BlockedUserService {
    private final JdbcClient db;

    public BlockedUserService(JdbcClient db) {
        this.db = db;
    }

    public record BlockedUser(UUID userId, String username, String firstName, String schoolName) {}

    @Transactional
    public void block(UUID blocker, UUID target) {
        if (blocker.equals(target)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot block yourself");
        }
        boolean exists = db.sql("select count(*) from profiles where user_id = :user")
            .param("user", target).query(Long.class).single() > 0;
        if (!exists) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
        }
        boolean alreadyBlocked = db.sql("""
            select count(*) from blocked_users
            where blocker_id = :blocker and blocked_id = :target
            """).param("blocker", blocker).param("target", target).query(Long.class).single() > 0;
        if (!alreadyBlocked) {
            db.sql("""
                insert into blocked_users(blocker_id, blocked_id)
                values (:blocker, :target)
                """).param("blocker", blocker).param("target", target).update();
        }
    }

    @Transactional(readOnly = true)
    public List<BlockedUser> list(UUID blocker) {
        return db.sql("""
            select p.user_id, p.username, p.first_name, p.school_name
            from blocked_users b
            join profiles p on p.user_id = b.blocked_id
            where b.blocker_id = :blocker
            order by p.username, p.first_name, p.user_id
            """).param("blocker", blocker).query((rs, row) -> new BlockedUser(
                rs.getObject("user_id", UUID.class), rs.getString("username"),
                rs.getString("first_name"), rs.getString("school_name")
            )).list();
    }

    @Transactional
    public void unblock(UUID blocker, UUID target) {
        db.sql("""
            delete from blocked_users
            where blocker_id = :blocker and blocked_id = :target
            """).param("blocker", blocker).param("target", target).update();
    }
}
