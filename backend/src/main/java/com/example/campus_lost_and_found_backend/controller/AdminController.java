package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.*;
import com.example.campus_lost_and_found_backend.repository.AuditLogRepository;
import com.example.campus_lost_and_found_backend.repository.ClaimRepository;
import com.example.campus_lost_and_found_backend.repository.ItemRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import com.example.campus_lost_and_found_backend.service.ClaimService;
import com.example.campus_lost_and_found_backend.service.ItemService;
import com.example.campus_lost_and_found_backend.service.NotificationService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping({"/admin", "/api/admin"})
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final ClaimRepository claimRepository;
    private final AuditLogRepository auditLogRepository;
    private final ClaimService claimService;
    private final ItemService itemService;
    private final NotificationService notificationService;

    public AdminController(
            ItemRepository itemRepository,
            UserRepository userRepository,
            ClaimRepository claimRepository,
            AuditLogRepository auditLogRepository,
            ClaimService claimService,
            ItemService itemService,
            NotificationService notificationService
    ) {
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.claimRepository = claimRepository;
        this.auditLogRepository = auditLogRepository;
        this.claimService = claimService;
        this.itemService = itemService;
        this.notificationService = notificationService;
    }

    @GetMapping("/analytics")
    public Map<String, Object> getAnalytics() {
        List<Item> allItems = itemRepository.findAll();
        List<User> allUsers = userRepository.findAll();
        List<Claim> allClaims = claimRepository.findAll();

        Map<String, Long> byCategory = allItems.stream()
                .collect(Collectors.groupingBy(
                        i -> i.getCategory() != null ? i.getCategory().name() : "OTHER",
                        Collectors.counting()
                ));

        Map<String, Long> byZone = allItems.stream()
                .collect(Collectors.groupingBy(
                        i -> (i.getCampusZone() != null && !i.getCampusZone().isBlank()) ? i.getCampusZone() : "Unspecified",
                        Collectors.counting()
                ));

        long pendingClaims = allClaims.stream().filter(c -> c.getStatus() == ClaimStatus.PENDING).count();
        long approvedClaims = allClaims.stream().filter(c -> c.getStatus() == ClaimStatus.APPROVED).count();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("stats", itemService.getPublicStats());
        res.put("totalUsers", allUsers.size());
        res.put("adminCount", allUsers.stream().filter(u -> "ADMIN".equalsIgnoreCase(u.getRole())).count());
        res.put("totalClaims", allClaims.size());
        res.put("pendingClaims", pendingClaims);
        res.put("approvedClaims", approvedClaims);
        res.put("byCategory", byCategory);
        res.put("byZone", byZone);
        return res;
    }

    @GetMapping("/users")
    public List<Map<String, Object>> getAllUsers() {
        return userRepository.findAll().stream()
                .map(AuthController::toUserMap)
                .toList();
    }

    @PutMapping("/users/{id}/role")
    public Map<String, Object> updateUserRole(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth
    ) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        String role = body.getOrDefault("role", "USER").toUpperCase();
        if (!role.equals("USER") && !role.equals("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be USER or ADMIN");
        }
        if (user.getEmail().equalsIgnoreCase(auth.getName()) && !"ADMIN".equals(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot remove your own ADMIN role");
        }
        user.setRole(role);
        userRepository.save(user);
        auditLogRepository.save(new AuditLog(auth.getName(), "CHANGE_ROLE", "USER", id,
                "Set role for " + user.getEmail() + " to " + role));
        return Map.of("message", "Role updated", "user", AuthController.toUserMap(user));
    }

    @PutMapping("/users/{id}/toggle-active")
    public Map<String, Object> toggleUserActive(@PathVariable Long id, Authentication auth) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (user.getEmail().equalsIgnoreCase(auth.getName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot deactivate your own admin account");
        }
        user.setActive(!Boolean.TRUE.equals(user.getActive()));
        userRepository.save(user);
        auditLogRepository.save(new AuditLog(auth.getName(), "TOGGLE_USER", "USER", id,
                (user.getActive() ? "Activated " : "Deactivated ") + user.getEmail()));
        return Map.of("message", "User status updated", "user", AuthController.toUserMap(user));
    }

    @GetMapping("/items")
    public List<Item> getAllItems() {
        return itemRepository.findAllByOrderByCreatedAtDesc();
    }

    @DeleteMapping("/items/{id}")
    public Map<String, String> deleteItem(@PathVariable Long id, Authentication auth) {
        itemService.deleteItem(id, auth.getName(), true);
        auditLogRepository.save(new AuditLog(auth.getName(), "DELETE_ITEM", "ITEM", id, "Deleted item #" + id));
        return Map.of("message", "Item deleted successfully");
    }

    @PutMapping("/items/{id}/status")
    public Item updateItemStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth
    ) {
        String raw = body != null ? body.get("status") : null;
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status is required");
        }
        Item item = itemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));
        final ItemStatus next;
        try {
            next = ItemStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid item status");
        }
        item.setStatus(next);
        Item saved = itemRepository.save(item);
        auditLogRepository.save(new AuditLog(auth.getName(), "UPDATE_ITEM_STATUS", "ITEM", id,
                "Changed status to " + next));
        return saved;
    }

    @PutMapping("/items/{id}/approve")
    public Map<String, String> approveItem(@PathVariable Long id, Authentication auth) {
        Item item = itemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));
        item.setStatus(ItemStatus.FOUND);
        itemRepository.save(item);
        auditLogRepository.save(new AuditLog(auth.getName(), "APPROVE_ITEM", "ITEM", id, "Marked item FOUND"));
        return Map.of("message", "Item approved successfully");
    }

    @GetMapping("/claims")
    public List<Claim> getAllClaims() {
        return claimRepository.findAllByOrderByCreatedAtDesc();
    }

    @DeleteMapping("/claims/{id}")
    public Map<String, String> deleteClaim(@PathVariable Long id, Authentication auth) {
        claimRepository.findById(id).ifPresent(claimRepository::delete);
        auditLogRepository.save(new AuditLog(auth.getName(), "DELETE_CLAIM", "CLAIM", id, "Deleted claim #" + id));
        return Map.of("message", "Claim deleted successfully");
    }

    @PutMapping("/claims/{id}/approve")
    public Map<String, Object> approveClaim(@PathVariable Long id, Authentication auth) {
        Claim approved = claimService.approveClaim(id, auth.getName(), true, "Approved by Campus Admin");
        return Map.of(
                "message", "Claim approved successfully — item marked as CLAIMED",
                "claim", approved
        );
    }

    @PutMapping("/claims/{id}/reject")
    public Map<String, Object> rejectClaim(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication auth
    ) {
        String note = body != null ? body.get("note") : "Declined by Campus Admin";
        Claim rejected = claimService.rejectClaim(id, auth.getName(), true, note);
        return Map.of("message", "Claim rejected", "claim", rejected);
    }

    @GetMapping("/audit-logs")
    public List<AuditLog> getAuditLogs() {
        return auditLogRepository.findTop50ByOrderByCreatedAtDesc();
    }

    @PostMapping("/broadcast")
    public Map<String, Object> broadcastAlert(@RequestBody Map<String, String> body, Authentication auth) {
        String title = body.getOrDefault("title", "Campus Helpdesk Alert").trim();
        String message = body.getOrDefault("message", "").trim();
        if (message.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Broadcast message is required");
        }
        List<User> activeUsers = userRepository.findAll().stream()
                .filter(u -> Boolean.TRUE.equals(u.getActive()))
                .toList();
        for (User u : activeUsers) {
            notificationService.notifyUser(u.getEmail(), title, message, "SYSTEM", null);
        }
        auditLogRepository.save(new AuditLog(auth.getName(), "BROADCAST_ALERT", "SYSTEM", null,
                "Sent alert \"" + title + "\" to " + activeUsers.size() + " users"));
        return Map.of("message", "Broadcast sent to " + activeUsers.size() + " campus accounts");
    }

    @GetMapping(value = "/export/items.csv", produces = "text/csv")
    public ResponseEntity<String> exportItemsCsv() {
        StringBuilder sb = new StringBuilder("ID,Title,Status,Category,CampusZone,Location,Custody,HandoverDesk,Urgent,PosterEmail,CreatedAt\n");
        for (Item i : itemRepository.findAllByOrderByCreatedAtDesc()) {
            sb.append(i.getId()).append(',')
              .append(csv(i.getTitle())).append(',')
              .append(csv(i.getStatus() != null ? i.getStatus().name() : "")).append(',')
              .append(csv(i.getCategory() != null ? i.getCategory().name() : "")).append(',')
              .append(csv(i.getCampusZone())).append(',')
              .append(csv(i.getLocation())).append(',')
              .append(csv(i.getCustodyStatus())).append(',')
              .append(csv(i.getHandoverSpot())).append(',')
              .append(Boolean.TRUE.equals(i.getUrgent())).append(',')
              .append(csv(i.getUser() != null ? i.getUser().getEmail() : "")).append(',')
              .append(csv(i.getCreatedAt() != null ? i.getCreatedAt().toString() : ""))
              .append('\n');
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=campus-items-report.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(sb.toString());
    }

    @GetMapping(value = "/export/claims.csv", produces = "text/csv")
    public ResponseEntity<String> exportClaimsCsv() {
        StringBuilder sb = new StringBuilder("ClaimID,ItemTitle,ClaimantEmail,Status,HandoverCode,CreatedAt\n");
        for (Claim c : claimRepository.findAllByOrderByCreatedAtDesc()) {
            sb.append(c.getId()).append(',')
              .append(csv(c.getItem() != null ? c.getItem().getTitle() : "")).append(',')
              .append(csv(c.getClaimant() != null ? c.getClaimant().getEmail() : "")).append(',')
              .append(csv(c.getStatus() != null ? c.getStatus().name() : "")).append(',')
              .append(csv(c.getHandoverCode())).append(',')
              .append(csv(c.getCreatedAt() != null ? c.getCreatedAt().toString() : ""))
              .append('\n');
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=campus-claims-report.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(sb.toString());
    }

    private static String csv(String v) {
        if (v == null) return "\"\"";
        String safe = v;
        if (!safe.isEmpty() && ("=+-@\t\r".indexOf(safe.charAt(0)) >= 0)) {
            safe = "'" + safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
