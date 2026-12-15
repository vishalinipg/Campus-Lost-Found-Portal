package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.Claim;
import com.example.campus_lost_and_found_backend.security.LoginRateLimiter;
import com.example.campus_lost_and_found_backend.service.ClaimService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/claims")
public class ClaimController {

    private final ClaimService claimService;
    private final LoginRateLimiter rateLimiter;

    public ClaimController(ClaimService claimService, LoginRateLimiter rateLimiter) {
        this.claimService = claimService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/make")
    public ResponseEntity<Claim> makeClaim(@RequestBody Map<String, String> req, Authentication auth) {
        if (auth == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        String claimKey = "claim:" + auth.getName().toLowerCase();
        if (rateLimiter.isBlocked(claimKey, 15, 300)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many claim attempts. Please wait a few minutes.");
        }
        rateLimiter.recordAttempt(claimKey, 300);
        String itemIdStr = req.get("itemId");
        if (itemIdStr == null || itemIdStr.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "itemId is required");
        }
        final Long itemId;
        try {
            itemId = Long.parseLong(itemIdStr.trim());
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid itemId");
        }
        String desc = req.get("description");
        String proofImageUrl = req.get("imageUrl");
        String verificationAnswer = req.get("verificationAnswer");

        Claim created = claimService.makeClaim(itemId, auth.getName(), desc, proofImageUrl, verificationAnswer);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/item/{itemId}")
    public List<Claim> getClaims(@PathVariable Long itemId, Authentication auth) {
        return claimService.getClaimsForItem(itemId, auth.getName(), isAdmin(auth));
    }

    @PutMapping("/{claimId}/approve")
    public Claim approve(
            @PathVariable Long claimId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth
    ) {
        String note = body != null ? body.get("note") : null;
        return claimService.approveClaim(claimId, auth.getName(), isAdmin(auth), note);
    }

    @PutMapping("/{claimId}/reject")
    public Claim reject(
            @PathVariable Long claimId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth
    ) {
        String note = body != null ? body.get("note") : null;
        return claimService.rejectClaim(claimId, auth.getName(), isAdmin(auth), note);
    }

    @GetMapping("/mine")
    public List<Claim> getMyClaims(Authentication auth) {
        return claimService.getClaimsByUser(auth.getName());
    }

    @GetMapping("/received")
    public List<Claim> getReceivedClaims(Authentication auth) {
        return claimService.getClaimsReceivedByOwner(auth.getName());
    }

    @GetMapping("/user/{email}")
    public List<Claim> getClaimsByUser(@PathVariable String email, Authentication auth) {
        if (!auth.getName().equalsIgnoreCase(email) && !isAdmin(auth)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot inspect another student's claims");
        }
        return claimService.getClaimsByUser(email);
    }

    @DeleteMapping("/{claimId}")
    public ResponseEntity<?> withdrawClaim(@PathVariable Long claimId, Authentication auth) {
        claimService.withdrawClaim(claimId, auth.getName(), isAdmin(auth));
        return ResponseEntity.ok(Map.of("message", "Claim withdrawn successfully"));
    }

    private static boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
