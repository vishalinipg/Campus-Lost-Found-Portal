package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.Item;
import com.example.campus_lost_and_found_backend.repository.ItemRepository;
import com.example.campus_lost_and_found_backend.service.ItemService;
import com.example.campus_lost_and_found_backend.service.NotificationService;
import com.example.campus_lost_and_found_backend.util.CampusZoneCatalog;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/items", "/api/items"})
public class ItemController {

    private final ItemRepository itemRepository;
    private final ItemService itemService;
    private final NotificationService notificationService;

    public ItemController(
            ItemRepository itemRepository,
            ItemService itemService,
            NotificationService notificationService
    ) {
        this.itemRepository = itemRepository;
        this.itemService = itemService;
        this.notificationService = notificationService;
    }

    @PostMapping
    public ResponseEntity<Item> createItem(@RequestBody Item newItem, Authentication auth) {
        if (auth == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Item saved = itemService.createItem(newItem, auth.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping
    public List<Item> getAllItems(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String zone,
            @RequestParam(required = false) String custody,
            @RequestParam(required = false) Boolean urgentOnly,
            @RequestParam(required = false) String sort
    ) {
        return itemService.findFiltered(q, category, status, zone, custody, urgentOnly, sort);
    }

    @GetMapping("/stats")
    public Map<String, Object> getStats() {
        return itemService.getPublicStats();
    }

    @GetMapping("/leaderboard")
    public List<Map<String, Object>> getLeaderboard() {
        return itemService.getFinderLeaderboard();
    }

    @GetMapping("/zones")
    public List<Map<String, Object>> getCampusZones() {
        return CampusZoneCatalog.toMapList();
    }

    @GetMapping("/mine")
    public List<Item> getMyItems(Authentication auth) {
        if (auth == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return itemRepository.findByUser_EmailIgnoreCaseOrderByCreatedAtDesc(auth.getName());
    }

    @GetMapping("/user/{email}")
    public List<Item> getItemsByUser(@PathVariable String email, Authentication auth) {
        if (auth == null || (!auth.getName().equalsIgnoreCase(email) && !isAdmin(auth))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot inspect another student's item history");
        }
        return itemRepository.findByUser_EmailIgnoreCaseOrderByCreatedAtDesc(email);
    }

    @GetMapping("/{id}")
    public Item getItem(@PathVariable Long id) {
        return itemService.getAndTrackView(id);
    }

    @GetMapping("/{id}/matches")
    public List<Map<String, Object>> getMatches(@PathVariable Long id) {
        return itemService.findPotentialMatches(id);
    }

    @PutMapping("/{id}")
    public Item updateItem(@PathVariable Long id, @RequestBody Item newItem, Authentication auth) {
        return itemService.updateItem(id, newItem, auth.getName(), isAdmin(auth));
    }

    @PutMapping("/{id}/return")
    public Item markReturned(@PathVariable Long id, Authentication auth) {
        return itemService.markReturned(id, auth.getName(), isAdmin(auth));
    }

    @PostMapping("/{id}/verify-handover")
    public Item verifyHandover(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Authentication auth
    ) {
        return itemService.verifyHandoverCode(id, body.get("code"), auth.getName(), isAdmin(auth));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteItem(@PathVariable Long id, Authentication auth) {
        itemService.deleteItem(id, auth.getName(), isAdmin(auth));
        return ResponseEntity.ok(Map.of("message", "Item deleted successfully"));
    }

    @GetMapping("/notifications")
    public List<?> getNotifications(Authentication auth) {
        if (auth == null) return List.of();
        return notificationService.getForUser(auth.getName());
    }

    private static boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
