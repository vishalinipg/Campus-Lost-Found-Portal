package com.example.campus_lost_and_found_backend.service;

import com.example.campus_lost_and_found_backend.model.Notification;
import com.example.campus_lost_and_found_backend.repository.NotificationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class NotificationService {

    private final JavaMailSender mailSender;
    private final NotificationRepository notificationRepository;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    @Value("${app.auth.log-dev-reset-link:false}")
    private boolean logDevResetLink;

    public NotificationService(JavaMailSender mailSender, NotificationRepository notificationRepository) {
        this.mailSender = mailSender;
        this.notificationRepository = notificationRepository;
    }

    public Notification notifyUser(String userEmail, String title, String message, String type, Long relatedItemId) {
        if (userEmail == null || userEmail.isBlank()) return null;
        Notification n = new Notification(userEmail.trim().toLowerCase(), title, message, type, relatedItemId);
        return notificationRepository.save(n);
    }

    public List<Notification> getForUser(String userEmail) {
        return notificationRepository.findTop50ByUserEmailIgnoreCaseOrderByCreatedAtDesc(userEmail);
    }

    public long unreadCount(String userEmail) {
        return notificationRepository.countByUserEmailIgnoreCaseAndIsReadFalse(userEmail);
    }

    public void markRead(Long id, String userEmail) {
        notificationRepository.findById(id).ifPresent(n -> {
            if (n.getUserEmail().equalsIgnoreCase(userEmail)) {
                n.setIsRead(true);
                notificationRepository.save(n);
            }
        });
    }

    public void markAllRead(String userEmail) {
        List<Notification> list = notificationRepository.findTop50ByUserEmailIgnoreCaseOrderByCreatedAtDesc(userEmail);
        list.forEach(n -> n.setIsRead(true));
        notificationRepository.saveAll(list);
    }

    @Async
    public void sendMatchEmail(String to, String itemTitle, String location) {
        sendEmailSafe(
                to,
                "Campus Lost & Found — Possible Match Found!",
                "Hello!\n\n" +
                "Our campus matching engine found a possible match for \"" + itemTitle + "\" near:\n" +
                (location != null ? location : "Main Campus") + "\n\n" +
                "Open Campus Lost & Found to verify details and coordinate handover.\n\n" +
                "— Campus Lost & Found Team"
        );
    }

    @Async
    public void sendClaimStatusEmail(String to, String itemTitle, String status, String handoverCode) {
        String extra = handoverCode != null
                ? "\nHandover Verification Code: " + handoverCode + "\nShow this code at the campus handover desk or to the finder.\n"
                : "";
        sendEmailSafe(
                to,
                "Campus Lost & Found — Claim " + status,
                "Hello!\n\nYour claim for \"" + itemTitle + "\" has been " + status + "." + extra +
                "\nVisit Campus Lost & Found for full details.\n\n— Campus Lost & Found Team"
        );
    }

    @Async
    public void sendPasswordResetEmail(String to, String userName, String resetLink) {
        if (to == null || to.isBlank()) return;
        String safeName = (userName != null && !userName.isBlank()) ? userName : "Campus Member";
        String body = "Hello " + safeName + ",\n\n" +
                "We received a password reset request for your Campus Lost & Found account.\n" +
                "Use the link below within 15 minutes to choose a new password:\n\n" +
                resetLink + "\n\n" +
                "If you did not request this reset, you can safely ignore this email — your password has not changed.\n\n" +
                "— Campus Lost & Found Team";

        if (mailPassword == null || mailPassword.isBlank()) {
            if (logDevResetLink) {
                System.out.println("[DEV RESET LINK - SMTP NOT CONFIGURED] Account: " + to + " | Link: " + resetLink);
            }
            return;
        }
        sendEmailSafe(to, "Campus Lost & Found — Password Reset Request (15 min expiry)", body);
    }

    private void sendEmailSafe(String to, String subject, String body) {
        if (to == null || to.isBlank() || mailPassword == null || mailPassword.isBlank()) {
            return;
        }
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setTo(to);
            msg.setSubject(subject);
            msg.setText(body);
            mailSender.send(msg);
        } catch (Exception e) {
            System.err.println("⚠️ Email delivery skipped/failed for " + to + ": " + e.getMessage());
        }
    }
}
