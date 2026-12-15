package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.Item;
import com.example.campus_lost_and_found_backend.model.ItemCategory;
import com.example.campus_lost_and_found_backend.model.ItemStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ItemRepository extends JpaRepository<Item, Long> {
    List<Item> findAllByOrderByCreatedAtDesc();
    List<Item> findByUser_EmailIgnoreCaseOrderByCreatedAtDesc(String email);
    List<Item> findByStatusOrderByCreatedAtDesc(ItemStatus status);
    List<Item> findByCategoryOrderByCreatedAtDesc(ItemCategory category);
    long countByStatus(ItemStatus status);
}
