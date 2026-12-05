package com.sparkz.sparkz.reviews;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reviews")
public class ReviewController {
    private final ReviewService service;
    public ReviewController(ReviewService service) { this.service = service; }
    public record Create(@Min(1) @Max(5) int score, @Size(max=2000) String comments) {}

    @GetMapping("/sessions/{sessionId}")
    public ReviewService.Status status(Principal principal, @PathVariable long sessionId) {
        return service.status(user(principal), sessionId);
    }

    @PostMapping("/sessions/{sessionId}")
    public ResponseEntity<Review> rate(Principal principal, @PathVariable long sessionId,
            @Valid @RequestBody Create request) {
        Review review = service.rate(user(principal), sessionId, request.score(), request.comments());
        return ResponseEntity.created(URI.create("/api/reviews/sessions/" + sessionId)).body(review);
    }

    private UUID user(Principal principal) { return UUID.fromString(principal.getName()); }
}
