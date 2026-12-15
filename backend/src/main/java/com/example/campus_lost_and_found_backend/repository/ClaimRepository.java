package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.Claim;
import com.example.campus_lost_and_found_backend.model.ClaimStatus;
import com.example.campus_lost_and_found_backend.model.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ClaimRepository extends JpaRepository<Claim, Long> {
    List<Claim> findByItem(Item item);
    List<Claim> findByItem_IdOrderByCreatedAtDesc(Long itemId);
    List<Claim> findByClaimant_Email(String email);
    List<Claim> findByClaimant_EmailIgnoreCaseOrderByCreatedAtDesc(String email);
    List<Claim> findByItem_User_EmailIgnoreCaseOrderByCreatedAtDesc(String email);
    List<Claim> findAllByOrderByCreatedAtDesc();

    @Query("""
        SELECT c FROM Claim c
        WHERE c.status IN (com.example.campus_lost_and_found_backend.model.ClaimStatus.PENDING,
                           com.example.campus_lost_and_found_backend.model.ClaimStatus.APPROVED)
          AND ((LOWER(c.claimant.email) = LOWER(:a) AND LOWER(c.item.user.email) = LOWER(:b))
            OR (LOWER(c.claimant.email) = LOWER(:b) AND LOWER(c.item.user.email) = LOWER(:a)))
    """)
    List<Claim> findActiveClaimsBetweenUsers(@Param("a") String a, @Param("b") String b);
    boolean existsByItem_IdAndClaimant_EmailIgnoreCaseAndStatus(Long itemId, String email, ClaimStatus status);
    long countByStatus(ClaimStatus status);
}
