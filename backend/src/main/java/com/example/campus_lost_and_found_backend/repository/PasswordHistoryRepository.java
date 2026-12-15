package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.PasswordHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PasswordHistoryRepository extends JpaRepository<PasswordHistory, Long> {
    List<PasswordHistory> findByUser_IdOrderByCreatedAtDesc(Long userId);
    boolean existsByUser_Id(Long userId);
}
