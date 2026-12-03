package com.sparkz.sparkz.blocked;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/blocked-users")
public class BlockedUserController {
    private final BlockedUserService service;

    public BlockedUserController(BlockedUserService service) {
        this.service = service;
    }

    @GetMapping
    public List<BlockedUserService.BlockedUser> list(Principal principal) {
        return service.list(currentUser(principal));
    }

    @PostMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(Principal principal, @PathVariable UUID userId) {
        service.block(currentUser(principal), userId);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(Principal principal, @PathVariable UUID userId) {
        service.unblock(currentUser(principal), userId);
    }

    private UUID currentUser(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid user identity");
        }
    }
}
