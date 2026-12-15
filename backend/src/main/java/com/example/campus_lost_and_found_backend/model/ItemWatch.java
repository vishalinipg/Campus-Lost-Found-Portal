package com.example.campus_lost_and_found_backend.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "item_watches")
public class ItemWatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String userEmail;

    @Column(nullable = false, length = 160)
    private String keyword;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ItemCategory category;

    @Column(length = 120)
    private String campusZone;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ItemStatus targetStatus = ItemStatus.FOUND;

    private Boolean active = true;

    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }

    public String getKeyword() { return keyword; }
    public void setKeyword(String keyword) { this.keyword = keyword; }

    public ItemCategory getCategory() { return category; }
    public void setCategory(ItemCategory category) { this.category = category; }

    public String getCampusZone() { return campusZone; }
    public void setCampusZone(String campusZone) { this.campusZone = campusZone; }

    public ItemStatus getTargetStatus() { return targetStatus; }
    public void setTargetStatus(ItemStatus targetStatus) { this.targetStatus = targetStatus; }

    public Boolean getActive() { return active == null ? Boolean.TRUE : active; }
    public void setActive(Boolean active) { this.active = active; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
