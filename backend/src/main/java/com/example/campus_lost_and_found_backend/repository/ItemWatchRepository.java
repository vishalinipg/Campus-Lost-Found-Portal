package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.ItemWatch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ItemWatchRepository extends JpaRepository<ItemWatch, Long> {
    List<ItemWatch> findByUserEmailIgnoreCaseOrderByCreatedAtDesc(String userEmail);
    List<ItemWatch> findByActiveTrue();
}
