package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.ChatMessage;
import com.example.campus_lost_and_found_backend.model.Claim;
import com.example.campus_lost_and_found_backend.model.ClaimStatus;
import com.example.campus_lost_and_found_backend.model.User;
import com.example.campus_lost_and_found_backend.repository.ChatMessageRepository;
import com.example.campus_lost_and_found_backend.repository.ClaimRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import com.example.campus_lost_and_found_backend.security.LoginRateLimiter;
import com.example.campus_lost_and_found_backend.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/messages")
public class ChatMessageController {

    private final ChatMessageRepository repo;
    private final UserRepository userRepo;
    private final ClaimRepository claimRepo;
    private final NotificationService notificationService;
    private final SimpMessagingTemplate messagingTemplate;
    private final LoginRateLimiter rateLimiter;

    public ChatMessageController(
            ChatMessageRepository repo,
            UserRepository userRepo,
            ClaimRepository claimRepo,
            NotificationService notificationService,
            SimpMessagingTemplate messagingTemplate,
            LoginRateLimiter rateLimiter
    ) {
        this.repo = repo;
        this.userRepo = userRepo;
        this.claimRepo = claimRepo;
        this.notificationService = notificationService;
        this.messagingTemplate = messagingTemplate;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/send")
    public ChatMessage sendMessage(@RequestBody Map<String, Object> req, Authentication auth) {
        String sender = auth.getName().toLowerCase(Locale.ROOT);
        String msgKey = "chat:" + sender;
        if (rateLimiter.isBlocked(msgKey, 60, 60)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Sending too many messages. Please slow down.");
        }
        rateLimiter.recordAttempt(msgKey, 60);
        String receiver = req.get("receiverEmail") != null ? req.get("receiverEmail").toString().trim().toLowerCase(Locale.ROOT) : "";
        String content = req.get("content") != null ? req.get("content").toString().trim() : "";

        if (receiver.isEmpty() || content.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Receiver and message content are required");
        }
        if (content.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message content must be 2000 characters or fewer");
        }
        if (sender.equalsIgnoreCase(receiver)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot send a message to yourself");
        }

        User senderUser = userRepo.findByEmailIgnoreCase(sender)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sender account not found"));
        User receiverUser = userRepo.findByEmailIgnoreCase(receiver)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipient account not found"));

        if (!Boolean.TRUE.equals(senderUser.getActive()) || !Boolean.TRUE.equals(receiverUser.getActive())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Messaging is disabled for inactive accounts");
        }
        if (!canChat(senderUser, receiverUser, claimRepo)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Direct peer messaging is only allowed for active Claim Requests (PENDING or APPROVED) or with Campus Admins.");
        }

        ChatMessage msg = new ChatMessage();
        msg.setSenderEmail(senderUser.getEmail().toLowerCase(Locale.ROOT));
        msg.setReceiverEmail(receiverUser.getEmail().toLowerCase(Locale.ROOT));
        msg.setContent(content);
        msg.setIsRead(false);
        msg.setSentAt(LocalDateTime.now());
        if (req.get("itemId") != null && !req.get("itemId").toString().isBlank()) {
            try {
                msg.setItemId(Long.parseLong(req.get("itemId").toString().trim()));
            } catch (NumberFormatException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid itemId");
            }
        }

        ChatMessage saved = repo.save(msg);

        notificationService.notifyUser(
                saved.getReceiverEmail(),
                "New Message",
                senderUser.getEmail() + ": " + (content.length() > 80 ? content.substring(0, 80) + "..." : content),
                "CHAT",
                saved.getItemId()
        );

        try {
            messagingTemplate.convertAndSend("/topic/chat." + sanitizeTopic(saved.getReceiverEmail()), saved);
            messagingTemplate.convertAndSend("/topic/chat." + sanitizeTopic(saved.getSenderEmail()), saved);
        } catch (Exception ignored) {}

        return saved;
    }

    @GetMapping("/history")
    public List<ChatMessage> getHistory(
            @RequestParam(required = false) String user1,
            @RequestParam(required = false) String user2,
            @RequestParam(required = false) String partner,
            Authentication auth
    ) {
        String me = auth.getName();
        String other = partner != null && !partner.isBlank()
                ? partner
                : (user2 != null && !user2.equalsIgnoreCase(me) ? user2 : user1);

        if (other == null || other.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chat partner is required");
        }

        User meUser = userRepo.findByEmailIgnoreCase(me)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        User otherUser = userRepo.findByEmailIgnoreCase(other)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Chat partner not found"));

        if (!canChat(meUser, otherUser, claimRepo)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Direct peer messaging is only allowed for active Claim Requests or with Campus Admins.");
        }

        List<ChatMessage> msgs = repo.findConversation(me, other);
        List<ChatMessage> toMarkRead = msgs.stream()
                .filter(m -> m.getReceiverEmail().equalsIgnoreCase(me) && !Boolean.TRUE.equals(m.getIsRead()))
                .toList();
        if (!toMarkRead.isEmpty()) {
            toMarkRead.forEach(m -> m.setIsRead(true));
            repo.saveAll(toMarkRead);
        }
        return msgs;
    }

    @GetMapping("/conversations")
    public List<Map<String, Object>> getConversations(Authentication auth) {
        String me = auth.getName().toLowerCase(Locale.ROOT);
        User meUser = userRepo.findByEmailIgnoreCase(me).orElse(null);
        boolean meIsAdmin = meUser != null && isAdminUser(meUser);
        List<ChatMessage> all = repo.findAllForUserOrderBySentAtDesc(me);

        Map<String, Map<String, Object>> threads = new LinkedHashMap<>();
        for (ChatMessage m : all) {
            String partnerEmail = m.getSenderEmail().equalsIgnoreCase(me)
                    ? m.getReceiverEmail().toLowerCase(Locale.ROOT)
                    : m.getSenderEmail().toLowerCase(Locale.ROOT);

            User partnerUser = userRepo.findByEmailIgnoreCase(partnerEmail).orElse(null);
            if (!meIsAdmin && (partnerUser == null || (!isAdminUser(partnerUser) && claimRepo.findActiveClaimsBetweenUsers(me, partnerEmail).isEmpty()))) {
                continue;
            }

            Map<String, Object> thread = threads.get(partnerEmail);
            if (thread == null) {
                thread = new LinkedHashMap<>();
                thread.put("partnerEmail", partnerEmail);
                thread.put("partnerName", partnerUser != null ? partnerUser.getName() : partnerEmail);
                thread.put("partnerRole", partnerUser != null && partnerUser.getRole() != null ? partnerUser.getRole().toUpperCase(Locale.ROOT) : "USER");
                thread.put("lastMessage", m.getContent());
                thread.put("lastSentAt", m.getSentAt());
                thread.put("itemId", m.getItemId());
                thread.put("unread", 0L);
                threads.put(partnerEmail, thread);
            }
            if (m.getReceiverEmail().equalsIgnoreCase(me) && !Boolean.TRUE.equals(m.getIsRead())) {
                thread.put("unread", ((Long) thread.get("unread")) + 1L);
            }
        }
        return new ArrayList<>(threads.values());
    }

    @GetMapping("/contacts")
    public List<Map<String, Object>> getContacts(Authentication auth) {
        String me = auth.getName().toLowerCase(Locale.ROOT);
        User meUser = userRepo.findByEmailIgnoreCase(me).orElse(null);
        boolean meIsAdmin = meUser != null && isAdminUser(meUser);

        Set<String> claimPartners = new LinkedHashSet<>();
        if (!meIsAdmin) {
            for (Claim c : claimRepo.findByClaimant_EmailIgnoreCaseOrderByCreatedAtDesc(me)) {
                if ((c.getStatus() == ClaimStatus.PENDING || c.getStatus() == ClaimStatus.APPROVED)
                        && c.getItem() != null && c.getItem().getUser() != null && c.getItem().getUser().getEmail() != null) {
                    claimPartners.add(c.getItem().getUser().getEmail().toLowerCase(Locale.ROOT));
                }
            }
            for (Claim c : claimRepo.findByItem_User_EmailIgnoreCaseOrderByCreatedAtDesc(me)) {
                if ((c.getStatus() == ClaimStatus.PENDING || c.getStatus() == ClaimStatus.APPROVED)
                        && c.getClaimant() != null && c.getClaimant().getEmail() != null) {
                    claimPartners.add(c.getClaimant().getEmail().toLowerCase(Locale.ROOT));
                }
            }
        }

        return userRepo.findAll().stream()
                .filter(u -> Boolean.TRUE.equals(u.getActive()))
                .filter(u -> u.getEmail() != null && !u.getEmail().equalsIgnoreCase(me))
                .filter(u -> meIsAdmin || isAdminUser(u) || claimPartners.contains(u.getEmail().toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(u -> u.getName() != null ? u.getName().toLowerCase(Locale.ROOT) : u.getEmail().toLowerCase(Locale.ROOT)))
                .map(u -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    String role = u.getRole() != null ? u.getRole().toUpperCase(Locale.ROOT) : "USER";
                    m.put("name", u.getName() != null && !u.getName().isBlank() ? u.getName() : u.getEmail());
                    m.put("email", u.getEmail());
                    m.put("netId", u.getNetId() != null ? u.getNetId() : "");
                    m.put("role", role);
                    m.put("relation", "ADMIN".equals(role) ? "ADMIN" : (claimPartners.contains(u.getEmail().toLowerCase(Locale.ROOT)) ? "CLAIM" : "USER"));
                    return m;
                })
                .toList();
    }

    public static boolean canChat(User a, User b, ClaimRepository claimRepo) {
        if (a == null || b == null || a.getEmail() == null || b.getEmail() == null) return false;
        if (!Boolean.TRUE.equals(a.getActive()) || !Boolean.TRUE.equals(b.getActive())) return false;
        if (a.getEmail().equalsIgnoreCase(b.getEmail())) return false;
        if (isAdminUser(a) || isAdminUser(b)) return true;
        return !claimRepo.findActiveClaimsBetweenUsers(a.getEmail(), b.getEmail()).isEmpty();
    }

    public static boolean isAdminUser(User u) {
        return u != null && "ADMIN".equalsIgnoreCase(u.getRole());
    }

    public static String sanitizeTopic(String email) {
        return email.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }
}
