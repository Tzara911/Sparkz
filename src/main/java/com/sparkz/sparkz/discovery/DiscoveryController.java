package com.sparkz.sparkz.discovery;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/discovery")
public class DiscoveryController {
    private final DiscoveryService service;
    public DiscoveryController(DiscoveryService service) { this.service = service; }
    @GetMapping
    public DiscoveryService.Page browse(Principal principal,
            @RequestParam(required = false) @Positive Long skillId,
            @RequestParam(required = false) DiscoveryService.SkillType skillType,
            @RequestParam(required = false) @Min(1) @Max(7) Integer day,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime startTime,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.TIME) LocalTime endTime,
            @RequestParam(required = false) String timeZone,
            @RequestParam(required = false) @DecimalMin("1.0") @DecimalMax("5.0") Double minTeacherRating,
            @RequestParam(defaultValue = "false") boolean recommended,
            @RequestParam(required=false) LocalDate rankingDate,
            @RequestParam(defaultValue = "0") @Min(0) int offset,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        var window = AvailabilityWindow.from(date, startTime, endTime, timeZone, day);
        return service.browse(UUID.fromString(principal.getName()), skillId, skillType, day,
            minTeacherRating, recommended, offset, limit, window, rankingDate==null?LocalDate.now(java.time.ZoneOffset.UTC):rankingDate);
    }
    @GetMapping("/incoming")
    public List<DiscoveryService.RankedRequest> incoming(Principal principal,@RequestParam DiscoveryService.RequestSort sort,
            @RequestParam(required=false) LocalDate rankingDate,@RequestParam(defaultValue="0") @Min(0) int offset,
            @RequestParam(defaultValue="2147483647") @Min(1) int limit) {
        return service.incoming(UUID.fromString(principal.getName()),sort,
            rankingDate==null?LocalDate.now(java.time.ZoneOffset.UTC):rankingDate,offset,limit);
    }

    @GetMapping("/{userId}")
    public DiscoveryService.Person profile(Principal principal, @PathVariable UUID userId) {
        return service.profile(UUID.fromString(principal.getName()), userId);
    }
}
