package com.sparkz.sparkz.reviews;

import java.time.Instant;
import java.util.UUID;

public record Review(long reviewId, long sessionId, UUID authorUid, UUID targetUid,
        int score, String reviewType, String comments, Instant createdAt) {}
