package com.example.campus_lost_and_found_backend.service;

import com.example.campus_lost_and_found_backend.model.*;
import com.example.campus_lost_and_found_backend.repository.AuditLogRepository;
import com.example.campus_lost_and_found_backend.repository.ClaimRepository;
import com.example.campus_lost_and_found_backend.repository.ItemRepository;
import com.example.campus_lost_and_found_backend.repository.ItemWatchRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import com.example.campus_lost_and_found_backend.util.CampusZoneCatalog;
import com.example.campus_lost_and_found_backend.util.MatchUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.File;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ItemService {

    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final ClaimRepository claimRepository;
    private final ItemWatchRepository watchRepository;
    private final AuditLogRepository auditLogRepository;
    private final NotificationService notificationService;

    public ItemService(
            ItemRepository itemRepository,
            UserRepository userRepository,
            ClaimRepository claimRepository,
            ItemWatchRepository watchRepository,
            AuditLogRepository auditLogRepository,
            NotificationService notificationService
    ) {
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.claimRepository = claimRepository;
        this.watchRepository = watchRepository;
        this.auditLogRepository = auditLogRepository;
        this.notificationService = notificationService;
    }

    @Transactional
    public Item createItem(Item newItem, String authenticatedEmail) {
        if (newItem.getTitle() == null || newItem.getTitle().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Item title is required");
        }
        String cleanTitle = newItem.getTitle().trim();
        if (cleanTitle.length() > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Item title must be 180 characters or fewer");
        }
        if (newItem.getDescription() != null && newItem.getDescription().length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Description must be 2000 characters or fewer");
        }
        newItem.setTitle(cleanTitle);
        newItem.setImageUrl(sanitizeMediaUrl(newItem.getImageUrl()));
        User owner = userRepository.findByEmailIgnoreCase(authenticatedEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Authenticated user not found"));
        if (!Boolean.TRUE.equals(owner.getActive())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Inactive accounts cannot post items");
        }

        newItem.setId(null);
        newItem.setUser(owner);
        if (newItem.getCategory() == null) newItem.setCategory(ItemCategory.OTHER);
        if (newItem.getStatus() == null) {
            newItem.setStatus(ItemStatus.LOST);
        } else if (newItem.getStatus() != ItemStatus.LOST && newItem.getStatus() != ItemStatus.FOUND) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New reports can only start as LOST or FOUND");
        }
        String custody = newItem.getCustodyStatus() != null ? newItem.getCustodyStatus().trim().toUpperCase(Locale.ROOT) : "WITH_FINDER";
        if (!"WITH_FINDER".equals(custody) && !"DEPOSITED_AT_DESK".equals(custody)) {
            custody = "WITH_FINDER";
        }
        newItem.setCustodyStatus(custody);
        newItem.setViewCount(0L);
        newItem.setCreatedAt(LocalDateTime.now());
        newItem.setUpdatedAt(LocalDateTime.now());

        enrichCampusZoneCoordinates(newItem);

        Item saved = itemRepository.save(newItem);
        runAutoMatch(saved);
        triggerWatchAlerts(saved);
        return saved;
    }

    public List<Item> findFiltered(
            String q,
            String category,
            String status,
            String zone,
            String custody,
            Boolean urgentOnly,
            String sort
    ) {
        List<Item> all = itemRepository.findAllByOrderByCreatedAtDesc();
        var stream = all.stream()
                .filter(i -> {
                    if (q != null && !q.isBlank()) {
                        String needle = q.trim().toLowerCase();
                        boolean hit = (i.getTitle() != null && i.getTitle().toLowerCase().contains(needle))
                                || (i.getDescription() != null && i.getDescription().toLowerCase().contains(needle))
                                || (i.getLocation() != null && i.getLocation().toLowerCase().contains(needle))
                                || (i.getCampusZone() != null && i.getCampusZone().toLowerCase().contains(needle))
                                || (i.getHandoverSpot() != null && i.getHandoverSpot().toLowerCase().contains(needle));
                        if (!hit) return false;
                    }
                    if (category != null && !category.isBlank()) {
                        if (i.getCategory() == null || !i.getCategory().name().equalsIgnoreCase(category.trim())) return false;
                    }
                    if (status != null && !status.isBlank()) {
                        if (i.getStatus() == null || !i.getStatus().name().equalsIgnoreCase(status.trim())) return false;
                    }
                    if (zone != null && !zone.isBlank()) {
                        if (i.getCampusZone() == null || !i.getCampusZone().equalsIgnoreCase(zone.trim())) return false;
                    }
                    if (custody != null && !custody.isBlank()) {
                        if (!i.getCustodyStatus().equalsIgnoreCase(custody.trim())) return false;
                    }
                    if (Boolean.TRUE.equals(urgentOnly)) {
                        if (!Boolean.TRUE.equals(i.getUrgent())) return false;
                    }
                    return true;
                });

        if ("oldest".equalsIgnoreCase(sort)) {
            stream = stream.sorted(Comparator.comparing(Item::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        } else if ("urgent".equalsIgnoreCase(sort)) {
            stream = stream.sorted(Comparator
                    .comparing((Item i) -> Boolean.TRUE.equals(i.getUrgent())).reversed()
                    .thenComparing(Item::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        } else if ("views".equalsIgnoreCase(sort)) {
            stream = stream.sorted(Comparator
                    .comparing(Item::getViewCount, Comparator.reverseOrder())
                    .thenComparing(Item::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        }
        return stream.toList();
    }

    @Transactional
    public Item getAndTrackView(Long id) {
        Item item = itemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));
        item.setViewCount(item.getViewCount() + 1);
        return itemRepository.save(item);
    }

    public List<Map<String, Object>> findPotentialMatches(Long itemId) {
        Item source = itemRepository.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        if (source.getStatus() != ItemStatus.LOST && source.getStatus() != ItemStatus.FOUND) {
            return List.of();
        }
        ItemStatus targetStatus = (source.getStatus() == ItemStatus.LOST) ? ItemStatus.FOUND : ItemStatus.LOST;

        return itemRepository.findByStatusOrderByCreatedAtDesc(targetStatus).stream()
                .filter(candidate -> !candidate.getId().equals(source.getId()))
                .map(candidate -> {
                    MatchUtil.MatchResult result = MatchUtil.evaluateMatch(source, candidate);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("item", candidate);
                    m.put("score", result.score());
                    m.put("percent", Math.round(result.score() * 100));
                    m.put("reasons", result.reasons());
                    if (result.distanceMeters() != null) {
                        m.put("distanceMeters", result.distanceMeters());
                    }
                    return m;
                })
                .filter(m -> ((Double) m.get("score")) >= 0.30)
                .sorted((a, b) -> Double.compare((Double) b.get("score"), (Double) a.get("score")))
                .limit(5)
                .toList();
    }

    @Transactional
    public Item updateItem(Long id, Item updated, String actorEmail, boolean isAdmin) {
        Item existing = itemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        boolean isOwner = existing.getUser() != null && existing.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster or an admin can edit this item");
        }
        if (!isAdmin && (existing.getStatus() == ItemStatus.CLAIMED || existing.getStatus() == ItemStatus.RETURNED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Claimed or returned items cannot be modified directly");
        }

        if (updated.getTitle() != null && !updated.getTitle().isBlank()) {
            String t = updated.getTitle().trim();
            if (t.length() > 180) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Item title too long");
            existing.setTitle(t);
        }
        if (updated.getDescription() != null) {
            if (updated.getDescription().length() > 2000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Description too long");
            existing.setDescription(updated.getDescription().trim());
        }
        if (updated.getLocation() != null) existing.setLocation(updated.getLocation().trim());
        if (updated.getCampusZone() != null) existing.setCampusZone(updated.getCampusZone().trim());
        if (updated.getLatitude() != null) existing.setLatitude(updated.getLatitude());
        if (updated.getLongitude() != null) existing.setLongitude(updated.getLongitude());
        if (updated.getHandoverSpot() != null) existing.setHandoverSpot(updated.getHandoverSpot().trim());
        if (updated.getCustodyStatus() != null && !updated.getCustodyStatus().isBlank()) {
            String custody = updated.getCustodyStatus().trim().toUpperCase(Locale.ROOT);
            if ("WITH_FINDER".equals(custody) || "DEPOSITED_AT_DESK".equals(custody)
                    || (isAdmin && "RETURNED_TO_OWNER".equals(custody))) {
                existing.setCustodyStatus(custody);
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid custody status");
            }
        }
        if (updated.getUrgent() != null) existing.setUrgent(updated.getUrgent());
        if (updated.getBountyNote() != null) existing.setBountyNote(updated.getBountyNote().trim());
        if (updated.getVerificationHint() != null) existing.setVerificationHint(updated.getVerificationHint().trim());
        if (updated.getIncidentDate() != null) existing.setIncidentDate(updated.getIncidentDate());
        if (updated.getCategory() != null) existing.setCategory(updated.getCategory());
        if (updated.getStatus() != null) {
            if (!isAdmin && updated.getStatus() != ItemStatus.LOST && updated.getStatus() != ItemStatus.FOUND) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Claim and handover verification must be used to mark items CLAIMED or RETURNED");
            }
            existing.setStatus(updated.getStatus());
        }
        if (updated.getImageUrl() != null && !updated.getImageUrl().isBlank()) {
            existing.setImageUrl(sanitizeMediaUrl(updated.getImageUrl()));
        }
        existing.setUpdatedAt(LocalDateTime.now());

        enrichCampusZoneCoordinates(existing);
        return itemRepository.save(existing);
    }

    @Transactional
    public Item markReturned(Long id, String actorEmail, boolean isAdmin) {
        Item existing = itemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        boolean isOwner = existing.getUser() != null && existing.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster or an admin can mark this item returned");
        }
        existing.setStatus(ItemStatus.RETURNED);
        existing.setCustodyStatus("RETURNED_TO_OWNER");
        existing.setUpdatedAt(LocalDateTime.now());
        return itemRepository.save(existing);
    }

    @Transactional
    public Item verifyHandoverCode(Long itemId, String code, String actorEmail, boolean isAdmin) {
        if (code == null || code.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Handover code is required");
        }
        Item item = itemRepository.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        boolean isOwner = item.getUser() != null && item.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the item holder or an admin can verify handover");
        }

        Claim approved = claimRepository.findByItem_IdOrderByCreatedAtDesc(itemId).stream()
                .filter(c -> c.getStatus() == ClaimStatus.APPROVED)
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No approved claim found for this item"));

        if (approved.getHandoverCode() == null || !approved.getHandoverCode().equalsIgnoreCase(code.trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid handover code. Please check the claimant's code.");
        }

        item.setStatus(ItemStatus.RETURNED);
        item.setCustodyStatus("RETURNED_TO_OWNER");
        item.setUpdatedAt(LocalDateTime.now());
        Item saved = itemRepository.save(item);

        if (approved.getClaimant() != null) {
            notificationService.notifyUser(
                    approved.getClaimant().getEmail(),
                    "Handover Completed!",
                    "Handover code " + approved.getHandoverCode() + " verified. \"" + item.getTitle() + "\" is now marked RETURNED.",
                    "SYSTEM",
                    item.getId()
            );
        }
        auditLogRepository.save(new AuditLog(actorEmail, "VERIFY_HANDOVER", "ITEM", itemId,
                "Verified handover code " + approved.getHandoverCode() + " and marked item RETURNED"));

        return saved;
    }

    @Transactional
    public void deleteItem(Long id, String actorEmail, boolean isAdmin) {
        Item item = itemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Item not found"));

        boolean isOwner = item.getUser() != null && item.getUser().getEmail().equalsIgnoreCase(actorEmail);
        if (!isOwner && !isAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the poster or an admin can delete this item");
        }

        if (item.getImageUrl() != null && item.getImageUrl().startsWith("/uploads/")) {
            try {
                File dir = new File(System.getProperty("user.dir") + File.separator + "uploads").getCanonicalFile();
                String fileName = new File(item.getImageUrl().substring("/uploads/".length())).getName();
                File target = new File(dir, fileName).getCanonicalFile();
                if (target.toPath().normalize().startsWith(dir.toPath().normalize()) && target.exists()) {
                    target.delete();
                }
            } catch (Exception ignored) {}
        }
        itemRepository.delete(item);
    }

    public Map<String, Object> getPublicStats() {
        long lost = itemRepository.countByStatus(ItemStatus.LOST);
        long found = itemRepository.countByStatus(ItemStatus.FOUND);
        long claimed = itemRepository.countByStatus(ItemStatus.CLAIMED);
        long returned = itemRepository.countByStatus(ItemStatus.RETURNED);
        long total = lost + found + claimed + returned;
        long reunited = claimed + returned;
        double recoveryRate = total > 0 ? Math.round((reunited * 1000.0) / total) / 10.0 : 0.0;

        return Map.of(
                "total", total,
                "lost", lost,
                "found", found,
                "claimed", claimed,
                "returned", returned,
                "reunited", reunited,
                "recoveryRate", recoveryRate
        );
    }

    public List<Map<String, Object>> getFinderLeaderboard() {
        List<Item> items = itemRepository.findAll();
        Map<String, List<Item>> byUser = items.stream()
                .filter(i -> i.getUser() != null
                        && Boolean.TRUE.equals(i.getUser().getActive())
                        && !"ADMIN".equalsIgnoreCase(i.getUser().getRole())
                        && (i.getStatus() == ItemStatus.FOUND || i.getStatus() == ItemStatus.CLAIMED || i.getStatus() == ItemStatus.RETURNED))
                .collect(Collectors.groupingBy(i -> i.getUser().getEmail().toLowerCase()));

        return byUser.entrySet().stream()
                .map(entry -> {
                    List<Item> list = entry.getValue();
                    User u = list.get(0).getUser();
                    long returnedCount = list.stream().filter(i -> i.getStatus() == ItemStatus.RETURNED || i.getStatus() == ItemStatus.CLAIMED).count();
                    long foundCount = list.size();
                    long score = returnedCount * 3 + foundCount;

                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("name", u.getName());
                    row.put("netId", u.getNetId());
                    row.put("department", u.getDepartment() != null ? u.getDepartment() : "Campus Member");
                    row.put("reunitedCount", returnedCount);
                    row.put("reportsCount", foundCount);
                    row.put("points", score);
                    return row;
                })
                .sorted((a, b) -> Long.compare((Long) b.get("points"), (Long) a.get("points")))
                .limit(8)
                .toList();
    }

    public static String sanitizeMediaUrl(String url) {
        if (url == null || url.isBlank()) return null;
        String trimmed = url.trim();
        if (trimmed.contains("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image URL path");
        }
        if (trimmed.startsWith("/uploads/") || trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            return trimmed;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image URL scheme");
    }

    private void enrichCampusZoneCoordinates(Item item) {
        if ((item.getLatitude() == null || item.getLongitude() == null) && item.getCampusZone() != null) {
            CampusZoneCatalog.CampusZone zone = CampusZoneCatalog.findByIdOrName(item.getCampusZone());
            if (zone != null) {
                item.setCampusZone(zone.shortName());
                item.setLatitude(zone.lat());
                item.setLongitude(zone.lng());
                if ((item.getHandoverSpot() == null || item.getHandoverSpot().isBlank()) && item.getStatus() == ItemStatus.FOUND) {
                    item.setHandoverSpot(zone.handoverDesk());
                }
            }
        }
        if (item.getLocation() == null || item.getLocation().isBlank()) {
            item.setLocation(item.getCampusZone() != null ? item.getCampusZone() + ", Main Campus" : "Main Campus");
        }
    }

    private void runAutoMatch(Item saved) {
        if (saved.getStatus() != ItemStatus.LOST && saved.getStatus() != ItemStatus.FOUND) return;
        ItemStatus opposite = (saved.getStatus() == ItemStatus.LOST) ? ItemStatus.FOUND : ItemStatus.LOST;

        List<Item> candidates = itemRepository.findByStatusOrderByCreatedAtDesc(opposite);
        for (Item other : candidates) {
            if (other.getId().equals(saved.getId())) continue;
            if (saved.getUser() != null && other.getUser() != null
                    && saved.getUser().getEmail().equalsIgnoreCase(other.getUser().getEmail())) {
                continue;
            }
            double score = MatchUtil.scoreMatch(saved, other);
            if (score >= 0.45) {
                long pct = Math.round(score * 100);
                String where = saved.getLocation() != null ? saved.getLocation() : "Main Campus";
                if (saved.getUser() != null) {
                    notificationService.notifyUser(
                            saved.getUser().getEmail(),
                            "Smart Match (" + pct + "%)",
                            "\"" + other.getTitle() + "\" (" + other.getStatus() + ") may match your report \"" + saved.getTitle() + "\" near " + (other.getLocation() != null ? other.getLocation() : where) + ".",
                            "MATCH",
                            other.getId()
                    );
                    notificationService.sendMatchEmail(saved.getUser().getEmail(), saved.getTitle(), where);
                }
                if (other.getUser() != null) {
                    notificationService.notifyUser(
                            other.getUser().getEmail(),
                            "Smart Match (" + pct + "%)",
                            "New report \"" + saved.getTitle() + "\" (" + saved.getStatus() + ") may match your item \"" + other.getTitle() + "\" near " + where + ".",
                            "MATCH",
                            saved.getId()
                    );
                    notificationService.sendMatchEmail(other.getUser().getEmail(), other.getTitle(), where);
                }
            }
        }
    }

    private void triggerWatchAlerts(Item saved) {
        List<ItemWatch> activeWatches = watchRepository.findByActiveTrue();
        String haystack = ((saved.getTitle() != null ? saved.getTitle() : "") + " " +
                (saved.getDescription() != null ? saved.getDescription() : "") + " " +
                (saved.getLocation() != null ? saved.getLocation() : "")).toLowerCase();

        for (ItemWatch w : activeWatches) {
            if (saved.getUser() != null && saved.getUser().getEmail().equalsIgnoreCase(w.getUserEmail())) continue;
            if (w.getTargetStatus() != null && saved.getStatus() != w.getTargetStatus()) continue;
            if (w.getCategory() != null && saved.getCategory() != w.getCategory()) continue;
            if (w.getCampusZone() != null && !w.getCampusZone().isBlank()
                    && (saved.getCampusZone() == null || !saved.getCampusZone().equalsIgnoreCase(w.getCampusZone()))) {
                continue;
            }
            String kw = w.getKeyword() != null ? w.getKeyword().trim().toLowerCase() : "";
            if (!kw.isEmpty() && !haystack.contains(kw) && MatchUtil.similarity(kw, haystack) < 0.25) {
                continue;
            }
            notificationService.notifyUser(
                    w.getUserEmail(),
                    "Watchlist Alert: " + saved.getTitle(),
                    "A new " + saved.getStatus() + " report matching \"" + w.getKeyword() + "\" was posted near " +
                    (saved.getCampusZone() != null ? saved.getCampusZone() : saved.getLocation()) + ".",
                    "WATCH_ALERT",
                    saved.getId()
            );
            notificationService.sendMatchEmail(w.getUserEmail(), saved.getTitle(), saved.getLocation());
        }
    }
}
