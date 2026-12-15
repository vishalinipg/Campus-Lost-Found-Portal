package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.ItemCategory;
import com.example.campus_lost_and_found_backend.model.ItemStatus;
import com.example.campus_lost_and_found_backend.model.ItemWatch;
import com.example.campus_lost_and_found_backend.repository.ItemWatchRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/watches")
public class ItemWatchController {

    private final ItemWatchRepository watchRepository;

    public ItemWatchController(ItemWatchRepository watchRepository) {
        this.watchRepository = watchRepository;
    }

    @GetMapping
    public List<ItemWatch> listMine(Authentication auth) {
        return watchRepository.findByUserEmailIgnoreCaseOrderByCreatedAtDesc(auth.getName());
    }

    @PostMapping
    public ResponseEntity<ItemWatch> create(@RequestBody Map<String, String> body, Authentication auth) {
        String keyword = body.get("keyword") != null ? body.get("keyword").trim() : "";
        if (keyword.length() < 2 || keyword.length() > 160) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Watch keyword must be between 2 and 160 characters");
        }

        ItemWatch watch = new ItemWatch();
        watch.setUserEmail(auth.getName().toLowerCase());
        watch.setKeyword(keyword);
        try {
            if (body.get("category") != null && !body.get("category").isBlank()) {
                watch.setCategory(ItemCategory.valueOf(body.get("category").trim().toUpperCase()));
            }
            if (body.get("campusZone") != null && !body.get("campusZone").isBlank()) {
                watch.setCampusZone(body.get("campusZone").trim());
            }
            if (body.get("targetStatus") != null && !body.get("targetStatus").isBlank()) {
                watch.setTargetStatus(ItemStatus.valueOf(body.get("targetStatus").trim().toUpperCase()));
            } else {
                watch.setTargetStatus(ItemStatus.FOUND);
            }
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid watch category or status");
        }
        watch.setActive(true);
        return ResponseEntity.status(HttpStatus.CREATED).body(watchRepository.save(watch));
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id, Authentication auth) {
        ItemWatch w = watchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Watch alert not found"));
        if (!w.getUserEmail().equalsIgnoreCase(auth.getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot remove another user's watch alert");
        }
        watchRepository.delete(w);
        return Map.of("message", "Watch alert deleted");
    }
}
