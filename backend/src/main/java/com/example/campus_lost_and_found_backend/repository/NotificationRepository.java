package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findTop50ByUserEmailIgnoreCaseOrderByCreatedAtDesc(String userEmail);
    long countByUserEmailIgnoreCaseAndIsReadFalse(String userEmail);
}
