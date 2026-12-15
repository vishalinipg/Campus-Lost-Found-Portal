package com.example.campus_lost_and_found_backend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
@JsonInclude(JsonInclude.Include.NON_NULL)
@Entity
@Table(name = "items")
public class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 180)
    private String title;

    @Column(length = 2000)
    private String description;

    @Column(length = 255)
    private String location;

    @Column(length = 120)
    private String campusZone;

    private Double latitude;
    private Double longitude;

    @Column(length = 255)
    private String handoverSpot;

    @Column(length = 40)
    private String custodyStatus = "WITH_FINDER";

    private Boolean urgent = false;

    @Column(length = 255)
    private String bountyNote;

    private Long viewCount = 0L;

    @Column(length = 255)
    private String verificationHint;

    private LocalDate incidentDate;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ItemCategory category = ItemCategory.OTHER;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ItemStatus status = ItemStatus.LOST;

    @Column(length = 500)
    private String imageUrl;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "user_id")
    @JsonIgnoreProperties({
        "password",
        "phone",
        "registerNumber",
        "hostelOrBlock",
        "role",
        "active",
        "createdAt",
        "claims",
        "items",
        "hibernateLazyInitializer",
        "handler"
    })
    private User user;

    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnore
    private List<Claim> claims;

    public Item() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getCampusZone() { return campusZone; }
    public void setCampusZone(String campusZone) { this.campusZone = campusZone; }

    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }

    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }

    public String getHandoverSpot() { return handoverSpot; }
    public void setHandoverSpot(String handoverSpot) { this.handoverSpot = handoverSpot; }

    public String getCustodyStatus() { return custodyStatus != null ? custodyStatus : "WITH_FINDER"; }
    public void setCustodyStatus(String custodyStatus) { this.custodyStatus = custodyStatus; }

    public Boolean getUrgent() { return urgent == null ? Boolean.FALSE : urgent; }
    public void setUrgent(Boolean urgent) { this.urgent = urgent; }

    public String getBountyNote() { return bountyNote; }
    public void setBountyNote(String bountyNote) { this.bountyNote = bountyNote; }

    public Long getViewCount() { return viewCount == null ? 0L : viewCount; }
    public void setViewCount(Long viewCount) { this.viewCount = viewCount; }

    public String getVerificationHint() { return verificationHint; }
    public void setVerificationHint(String verificationHint) { this.verificationHint = verificationHint; }

    public LocalDate getIncidentDate() { return incidentDate; }
    public void setIncidentDate(LocalDate incidentDate) { this.incidentDate = incidentDate; }

    public ItemCategory getCategory() { return category; }
    public void setCategory(ItemCategory category) { this.category = category; }

    public ItemStatus getStatus() { return status; }
    public void setStatus(ItemStatus status) { this.status = status; }

    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public List<Claim> getClaims() { return claims; }
    public void setClaims(List<Claim> claims) { this.claims = claims; }
}
