package com.example.campus_lost_and_found_backend.service;

import com.example.campus_lost_and_found_backend.model.*;
import com.example.campus_lost_and_found_backend.repository.AuditLogRepository;
import com.example.campus_lost_and_found_backend.repository.ClaimRepository;
import com.example.campus_lost_and_found_backend.repository.ItemRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ClaimService {

    private static final SecureRandom RNG = new SecureRandom();

    private final ClaimRepository claimRepo;
    private final ItemRepository itemRepo;
    private final UserRepository userRepo;
    private final NotificationService notificationService;
    private final AuditLogRepository auditLogRepo;

    public ClaimService(
            ClaimRepository claimRepo,
            ItemRepository itemRepo,
            UserRepository userRepo,
            NotificationService notificationService,
            AuditLogRepository auditLogRepo
    ) {
        this.claimRepo = claimRepo;
        this.itemRepo = itemRepo;
        this.userRepo = userRepo;
        this.notificationService = notificationService;
        this.auditLogRepo = auditLogRepo;
    }

    @Transactional
    public Claim makeClaim(Long itemId, String userEmail, String description, String proofImageUrl, String verificationAnswer) {
        if (description == null || description.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please explain why this item belongs to you");
        }

        Item item = itemRepo.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        User claimant = userRepo.findByEmailIgnoreCase(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        if (!Boolean.TRUE.equals(claimant.getActive())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is inactive");
        }
        if (description.trim().length() > 1500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Claim explanation must be 1500 characters or fewer");
        }
        if (verificationAnswer != null && verificationAnswer.trim().length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verification answer must be 500 characters or fewer");
        }

        if (item.getUser() != null && item.getUser().getEmail().equalsIgnoreCase(claimant.getEmail())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot claim your own reported item");
        }

        if (item.getStatus() != ItemStatus.LOST && item.getStatus() != ItemStatus.FOUND) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This item has already been claimed or returned");
        }

        if (claimRepo.existsByItem_IdAndClaimant_EmailIgnoreCaseAndStatus(itemId, claimant.getEmail(), ClaimStatus.PENDING)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a pending claim on this item");
        }

        Claim claim = new Claim();
        claim.setItem(item);
        claim.setClaimant(claimant);
        claim.setDescription(description.trim());
        claim.setProofImageUrl(ItemService.sanitizeMediaUrl(proofImageUrl));
        claim.setVerificationAnswer(verificationAnswer);
        claim.setStatus(ClaimStatus.PENDING);

        Claim saved = claimRepo.save(claim);

        if (item.getUser() != null) {
            notificationService.notifyUser(
                    item.getUser().getEmail(),
                    "New Claim Request",
                    claimant.getName() + " submitted a claim for \"" + item.getTitle() + "\".",
                    "CLAIM_RECEIVED",
                    item.getId()
            );
        }

        return saved;
    }

    public List<Claim> getClaimsForItem(Long itemId, String requesterEmail, boolean isAdmin) {
        Item item = itemRepo.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        boolean isOwner = item.getUser() != null && item.getUser().getEmail().equalsIgnoreCase(requesterEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the item poster or an admin can inspect claims");
        }
        return claimRepo.findByItem_IdOrderByCreatedAtDesc(itemId);
    }

    @Transactional
    public Claim approveClaim(Long claimId, String actorEmail, boolean isAdmin, String reviewerNote) {
        Claim claim = claimRepo.findById(claimId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim not found"));

        Item item = claim.getItem();
        boolean isOwner = item != null && item.getUser() != null && item.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the item poster or an admin can approve this claim");
        }
        if (claim.getStatus() != ClaimStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This claim has already been resolved (" + claim.getStatus() + ")");
        }
        if (item != null && (item.getStatus() == ItemStatus.CLAIMED || item.getStatus() == ItemStatus.RETURNED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Item is already " + item.getStatus());
        }

        String handoverCode = "CLF-" + (1000 + RNG.nextInt(9000));
        claim.setStatus(ClaimStatus.APPROVED);
        claim.setHandoverCode(handoverCode);
        claim.setReviewerNote(reviewerNote);
        claim.setResolvedAt(LocalDateTime.now());
        Claim saved = claimRepo.save(claim);

        if (item != null) {
            item.setStatus(ItemStatus.CLAIMED);
            item.setUpdatedAt(LocalDateTime.now());
            itemRepo.save(item);

            // Auto-close competing pending claims for the same item
            List<Claim> others = claimRepo.findByItem_IdOrderByCreatedAtDesc(item.getId());
            for (Claim other : others) {
                if (!other.getId().equals(claim.getId()) && other.getStatus() == ClaimStatus.PENDING) {
                    other.setStatus(ClaimStatus.REJECTED);
                    other.setReviewerNote("Another claim was approved for this item.");
                    other.setResolvedAt(LocalDateTime.now());
                    claimRepo.save(other);

                    if (other.getClaimant() != null) {
                        notificationService.notifyUser(
                                other.getClaimant().getEmail(),
                                "Claim Closed",
                                "Your claim for \"" + item.getTitle() + "\" was closed because another claim was verified.",
                                "CLAIM_REJECTED",
                                item.getId()
                        );
                    }
                }
            }
        }

        if (claim.getClaimant() != null && item != null) {
            notificationService.notifyUser(
                    claim.getClaimant().getEmail(),
                    "Claim Approved! Code: " + handoverCode,
                    "Your claim for \"" + item.getTitle() + "\" was approved! Handover code: " + handoverCode +
                    (item.getHandoverSpot() != null ? " at " + item.getHandoverSpot() : ""),
                    "CLAIM_APPROVED",
                    item.getId()
            );
            notificationService.sendClaimStatusEmail(claim.getClaimant().getEmail(), item.getTitle(), "APPROVED", handoverCode);
        }

        auditLogRepo.save(new AuditLog(actorEmail, "APPROVE_CLAIM", "CLAIM", claim.getId(),
                "Approved claim for item #" + (item != null ? item.getId() : "?") + " with handover code " + handoverCode));

        return saved;
    }

    @Transactional
    public Claim rejectClaim(Long claimId, String actorEmail, boolean isAdmin, String reviewerNote) {
        Claim claim = claimRepo.findById(claimId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim not found"));

        Item item = claim.getItem();
        boolean isOwner = item != null && item.getUser() != null && item.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the item poster or an admin can reject this claim");
        }
        if (claim.getStatus() != ClaimStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This claim has already been resolved (" + claim.getStatus() + ")");
        }

        claim.setStatus(ClaimStatus.REJECTED);
        claim.setReviewerNote(reviewerNote);
        claim.setResolvedAt(LocalDateTime.now());
        Claim saved = claimRepo.save(claim);

        if (claim.getClaimant() != null && item != null) {
            notificationService.notifyUser(
                    claim.getClaimant().getEmail(),
                    "Claim Rejected",
                    "Your claim for \"" + item.getTitle() + "\" was declined." +
                    (reviewerNote != null && !reviewerNote.isBlank() ? " Note: " + reviewerNote : ""),
                    "CLAIM_REJECTED",
                    item.getId()
            );
        }

        auditLogRepo.save(new AuditLog(actorEmail, "REJECT_CLAIM", "CLAIM", claim.getId(),
                "Rejected claim for item #" + (item != null ? item.getId() : "?")));

        return saved;
    }

    public List<Claim> getClaimsByUser(String email) {
        return claimRepo.findByClaimant_EmailIgnoreCaseOrderByCreatedAtDesc(email);
    }

    public List<Claim> getClaimsReceivedByOwner(String email) {
        return claimRepo.findByItem_User_EmailIgnoreCaseOrderByCreatedAtDesc(email);
    }

    @Transactional
    public void withdrawClaim(Long claimId, String requesterEmail, boolean isAdmin) {
        Claim claim = claimRepo.findById(claimId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim not found"));
        boolean isClaimant = claim.getClaimant() != null && claim.getClaimant().getEmail().equalsIgnoreCase(requesterEmail);
        if (!isClaimant && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the claimant or an admin can withdraw this claim");
        }
        if (claim.getStatus() != ClaimStatus.PENDING && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending claims can be withdrawn");
        }
        claimRepo.delete(claim);
    }
}
