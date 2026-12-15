package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.service.NotificationService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public Map<String, Object> list(Authentication auth) {
        String email = auth.getName();
        return Map.of(
                "unreadCount", notificationService.unreadCount(email),
                "items", notificationService.getForUser(email)
        );
    }

    @PutMapping("/{id}/read")
    public Map<String, String> markRead(@PathVariable Long id, Authentication auth) {
        notificationService.markRead(id, auth.getName());
        return Map.of("message", "Marked read");
    }

    @PutMapping("/read-all")
    public Map<String, String> markAllRead(Authentication auth) {
        notificationService.markAllRead(auth.getName());
        return Map.of("message", "All notifications marked read");
    }
}
