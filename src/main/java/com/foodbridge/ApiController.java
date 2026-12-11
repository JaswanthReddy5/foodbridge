package com.foodbridge;

import com.foodbridge.Models.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class ApiController {

    private final FoodRepository repo;

    public ApiController(FoodRepository repo) {
        this.repo = repo;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "listings", repo.countListings(), "time", Instant.now().toString());
    }

    @GetMapping("/listings")
    public List<Listing> listings(@RequestParam(required = false) String status,
                                  @RequestParam(required = false) String area,
                                  @RequestParam(required = false) String q) {
        return repo.findListings(status, area, q);
    }

    @PostMapping("/listings")
    public ResponseEntity<?> create(@Valid @RequestBody NewListing in) {
        if (!Models.DONOR_TYPES.contains(in.donorType()))
            return error(HttpStatus.BAD_REQUEST, "donorType must be one of " + Models.DONOR_TYPES);
        if (!Models.CATEGORIES.contains(in.category()))
            return error(HttpStatus.BAD_REQUEST, "category must be one of " + Models.CATEGORIES);
        long id = repo.createListing(in);
        return ResponseEntity.status(HttpStatus.CREATED).body(repo.findListing(id).orElseThrow());
    }

    @PostMapping("/listings/{id}/claim")
    public ResponseEntity<?> claim(@PathVariable long id, @Valid @RequestBody ClaimRequest in) {
        if (repo.findListing(id).isEmpty()) return error(HttpStatus.NOT_FOUND, "Listing not found");
        if (!repo.claim(id, in.ngoName(), in.phone()))
            return error(HttpStatus.CONFLICT, "Sorry, this food was already claimed or has expired");
        return ResponseEntity.ok(repo.findListing(id).orElseThrow());
    }

    @PostMapping("/listings/{id}/pickup")
    public ResponseEntity<?> pickup(@PathVariable long id) {
        if (repo.findListing(id).isEmpty()) return error(HttpStatus.NOT_FOUND, "Listing not found");
        if (!repo.markPickedUp(id)) return error(HttpStatus.CONFLICT, "Only claimed listings can be marked picked up");
        return ResponseEntity.ok(repo.findListing(id).orElseThrow());
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return Map.of(
                "totals", repo.stats(),
                "leaderboard", repo.leaderboard(),
                "categories", repo.mealsByCategory(),
                "areas", repo.areas());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> invalid(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getField).distinct()
                .map(f -> f + " " + ex.getBindingResult().getFieldError(f).getDefaultMessage())
                .collect(Collectors.joining("; "));
        return error(HttpStatus.BAD_REQUEST, msg);
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("error", message));
    }
}
