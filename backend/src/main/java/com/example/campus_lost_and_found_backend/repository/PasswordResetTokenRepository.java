package com.example.campus_lost_and_found_backend.repository;

import com.example.campus_lost_and_found_backend.model.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;

import java.time.LocalDateTime;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {
    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    @Modifying
    void deleteByUser_Id(Long userId);

    @Modifying
    void deleteByExpiresAtBefore(LocalDateTime cutoff);
}
