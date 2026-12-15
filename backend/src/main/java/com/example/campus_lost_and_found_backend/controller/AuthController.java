package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.PasswordHistory;
import com.example.campus_lost_and_found_backend.model.PasswordResetToken;
import com.example.campus_lost_and_found_backend.model.User;
import com.example.campus_lost_and_found_backend.repository.PasswordHistoryRepository;
import com.example.campus_lost_and_found_backend.repository.PasswordResetTokenRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import com.example.campus_lost_and_found_backend.security.JwtService;
import com.example.campus_lost_and_found_backend.security.LoginRateLimiter;
import com.example.campus_lost_and_found_backend.service.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping({"/auth", "/api/auth"})
public class AuthController {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long RESET_TTL_MINUTES = 15L;

    private final UserRepository users;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordHistoryRepository passwordHistory;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;
    private final LoginRateLimiter rateLimiter;
    private final NotificationService notificationService;

    @Value("${app.auth.campus-only:true}")
    private boolean campusOnly;

    @Value("${app.auth.allowed-domains:srmist.edu.in}")
    private String allowedDomainsRaw;

    @Value("${app.auth.admin-emails:campuslostnfound@gmail.com}")
    private String adminEmailsRaw;

    @Value("${app.frontend.base-url:http://localhost:8095}")
    private String frontendBaseUrl;

    public AuthController(
            UserRepository users,
            PasswordResetTokenRepository resetTokens,
            PasswordHistoryRepository passwordHistory,
            PasswordEncoder encoder,
            JwtService jwtService,
            LoginRateLimiter rateLimiter,
            NotificationService notificationService
    ) {
        this.users = users;
        this.resetTokens = resetTokens;
        this.passwordHistory = passwordHistory;
        this.encoder = encoder;
        this.jwtService = jwtService;
        this.rateLimiter = rateLimiter;
        this.notificationService = notificationService;
    }

    @PostMapping("/signup")
    public ResponseEntity<?> signup(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String signupKey = "signup:" + resolveClientIp(request);
        if (rateLimiter.isBlocked(signupKey, 10, 300)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "error", "Too many signup attempts. Please wait a few minutes."
            ));
        }
        rateLimiter.recordAttempt(signupKey, 300);

        String name = safeTrim(body.get("name"));
        String email = safeTrim(body.get("email")).toLowerCase(Locale.ROOT);
        String password = body.get("password");
        String registerNumber = safeTrim(body.get("registerNumber")).toUpperCase(Locale.ROOT);
        String department = safeTrim(body.get("department"));
        String hostelOrBlock = safeTrim(body.get("hostelOrBlock"));
        String phone = safeTrim(body.get("phone"));

        if (name.isEmpty() || email.isEmpty() || password == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Name, valid campus email, and a strong password are required."
            ));
        }

        String strengthErr = validateStrongPassword(password, email);
        if (strengthErr != null) {
            return ResponseEntity.badRequest().body(Map.of("error", strengthErr));
        }

        if (!isAllowedEmail(email)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Please register with an authorized institutional campus email address."
            ));
        }

        if (users.existsByEmailIgnoreCase(email)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "error", "An account with this campus email already exists. Please use Sign In instead."
            ));
        }

        String encoded = encoder.encode(password);
        User user = new User();
        user.setName(name);
        user.setEmail(email);
        user.setPassword(encoded);
        user.setRole(isConfiguredAdmin(email) ? "ADMIN" : "USER");
        user.setNetId(extractNetId(email));
        if (!registerNumber.isEmpty()) user.setRegisterNumber(registerNumber);
        if (!department.isEmpty()) user.setDepartment(department);
        if (!hostelOrBlock.isEmpty()) user.setHostelOrBlock(hostelOrBlock);
        if (!phone.isEmpty()) user.setPhone(phone);
        user.setActive(true);

        User saved = users.save(user);
        recordPasswordHistory(saved, encoded);
        String token = jwtService.generateToken(saved);

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "Welcome to Campus Lost & Found!",
                "token", token,
                "user", toUserMap(saved)
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String identifier = safeTrim(body.get("email")).toLowerCase(Locale.ROOT);
        String password = body.get("password");

        if (identifier.isEmpty() || password == null || password.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Email/NetID and password are required."));
        }

        String email = resolveLoginEmail(identifier);

        String clientKey = resolveClientIp(request) + ":" + email;
        if (rateLimiter.isBlocked(clientKey)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "error", "Too many failed login attempts. Please try again in a few minutes."
            ));
        }

        if (!isAllowedEmail(email)) {
            rateLimiter.recordFailure(clientKey);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "error", "Please sign in with an authorized institutional campus email account."
            ));
        }

        User user = users.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || user.getPassword() == null) {
            rateLimiter.recordFailure(clientKey);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "error", "Invalid email or password."
            ));
        }

        if ("google_oauth".equalsIgnoreCase(user.getPassword()) || !encoder.matches(password, user.getPassword())) {
            rateLimiter.recordFailure(clientKey);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "error", "Invalid email or password."
            ));
        }

        if (!Boolean.TRUE.equals(user.getActive())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "error", "This account has been deactivated by campus administrators."
            ));
        }

        rateLimiter.reset(clientKey);
        String token = jwtService.generateToken(user);
        return ResponseEntity.ok(Map.of(
                "token", token,
                "user", toUserMap(user)
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication auth) {
        if (auth == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        User user = users.findByEmailIgnoreCase(auth.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));
        return ResponseEntity.ok(toUserMap(user));
    }

    @PutMapping("/profile")
    public ResponseEntity<?> updateProfile(Authentication auth, @RequestBody Map<String, String> body) {
        if (auth == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        User user = users.findByEmailIgnoreCase(auth.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (body.containsKey("name") && !safeTrim(body.get("name")).isEmpty()) {
            user.setName(safeTrim(body.get("name")));
        }
        if (body.containsKey("registerNumber")) {
            user.setRegisterNumber(safeTrim(body.get("registerNumber")).toUpperCase(Locale.ROOT));
        }
        if (body.containsKey("department")) {
            user.setDepartment(safeTrim(body.get("department")));
        }
        if (body.containsKey("hostelOrBlock")) {
            user.setHostelOrBlock(safeTrim(body.get("hostelOrBlock")));
        }
        if (body.containsKey("phone")) {
            user.setPhone(safeTrim(body.get("phone")));
        }
        if (user.getNetId() == null || user.getNetId().isBlank()) {
            user.setNetId(extractNetId(user.getEmail()));
        }

        User saved = users.save(user);
        return ResponseEntity.ok(Map.of(
                "message", "Profile updated",
                "user", toUserMap(saved)
        ));
    }

    @RequestMapping(value = "/change-password", method = {RequestMethod.PUT, RequestMethod.POST})
    @Transactional
    public ResponseEntity<?> changePassword(
            Authentication auth,
            @RequestBody Map<String, String> body,
            HttpServletRequest request
    ) {
        if (auth == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        String rateKey = "pwdchange:" + resolveClientIp(request) + ":" + auth.getName().toLowerCase(Locale.ROOT);
        if (rateLimiter.isBlocked(rateKey, 5, 900)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "error", "Too many failed current password attempts. Please try again in 15 minutes."
            ));
        }

        User user = users.findByEmailIgnoreCase(auth.getName())
                .orElseThrow(() -> new RuntimeException("User not found"));

        String currentPassword = body.get("currentPassword");
        String newPassword = body.get("newPassword");

        if (currentPassword == null || currentPassword.isEmpty() || !encoder.matches(currentPassword, user.getPassword())) {
            rateLimiter.recordAttempt(rateKey, 900);
            return ResponseEntity.badRequest().body(Map.of("error", "Current password is incorrect."));
        }

        if (isOldPassword(user, newPassword)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "It is one of your old passwords, try again with a different password."
            ));
        }

        String strengthErr = validateStrongPassword(newPassword, user.getEmail());
        if (strengthErr != null) {
            return ResponseEntity.badRequest().body(Map.of("error", strengthErr));
        }

        ensureCurrentPasswordRecorded(user);
        String encoded = encoder.encode(newPassword);
        user.setPassword(encoded);
        users.save(user);
        recordPasswordHistory(user, encoded);
        rateLimiter.reset(rateKey);
        return ResponseEntity.ok(Map.of("message", "Password updated successfully."));
    }

    @PostMapping("/forgot-password")
    @Transactional
    public ResponseEntity<?> forgotPassword(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String identifier = safeTrim(body.get("email")).toLowerCase(Locale.ROOT);
        if (identifier.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Please enter your campus email or NetID."));
        }

        String rateKey = "forgot:" + resolveClientIp(request) + ":" + identifier;
        if (rateLimiter.isBlocked(rateKey)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "error", "Too many password reset requests. Please try again in a few minutes."
            ));
        }
        rateLimiter.recordFailure(rateKey);

        String resolvedEmail = resolveLoginEmail(identifier);
        if (isAllowedEmail(resolvedEmail)) {
            users.findByEmailIgnoreCase(resolvedEmail).ifPresent(user -> {
                if (!Boolean.TRUE.equals(user.getActive())) return;

                resetTokens.deleteByUser_Id(user.getId());
                resetTokens.deleteByExpiresAtBefore(LocalDateTime.now());

                String rawToken = generateSecureToken();
                PasswordResetToken record = new PasswordResetToken();
                record.setUser(user);
                record.setTokenHash(sha256Hex(rawToken));
                record.setExpiresAt(LocalDateTime.now().plusMinutes(RESET_TTL_MINUTES));
                record.setUsed(false);
                record.setCreatedAt(LocalDateTime.now());
                resetTokens.save(record);

                String base = frontendBaseUrl.endsWith("/")
                        ? frontendBaseUrl.substring(0, frontendBaseUrl.length() - 1)
                        : frontendBaseUrl;
                String resetLink = base + "/?resetToken=" + rawToken;
                notificationService.sendPasswordResetEmail(user.getEmail(), user.getName(), resetLink);
            });
        }

        // Always return identical generic message to prevent account enumeration
        return ResponseEntity.ok(Map.of(
                "message", "If an active campus account matches that email or NetID, password reset instructions have been sent (valid for 15 minutes)."
        ));
    }

    @PostMapping("/reset-password")
    @Transactional
    public ResponseEntity<?> resetPassword(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String rateKey = "reset:" + resolveClientIp(request);
        if (rateLimiter.isBlocked(rateKey)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of(
                    "error", "Too many invalid reset attempts. Please try again in a few minutes."
            ));
        }

        String rawToken = safeTrim(body.get("token"));
        String newPassword = body.get("newPassword");

        if (rawToken.isEmpty() || newPassword == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Valid reset token and a strong new password are required."
            ));
        }

        String digest = sha256Hex(rawToken);
        PasswordResetToken record = resetTokens.findByTokenHash(digest).orElse(null);
        if (record == null || record.isUsed() || record.getExpiresAt().isBefore(LocalDateTime.now())) {
            rateLimiter.recordFailure(rateKey);
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "This password reset link or token is invalid or has expired."
            ));
        }

        User user = record.getUser();
        if (user == null || !Boolean.TRUE.equals(user.getActive())) {
            rateLimiter.recordFailure(rateKey);
            return ResponseEntity.badRequest().body(Map.of("error", "Account is not eligible for password reset."));
        }

        String strengthErr = validateStrongPassword(newPassword, user.getEmail());
        if (strengthErr != null) {
            return ResponseEntity.badRequest().body(Map.of("error", strengthErr));
        }

        if (isOldPassword(user, newPassword)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "It is one of your old passwords, try again with a different password."
            ));
        }

        ensureCurrentPasswordRecorded(user);
        String encoded = encoder.encode(newPassword);
        user.setPassword(encoded);
        users.save(user);
        recordPasswordHistory(user, encoded);

        record.setUsed(true);
        resetTokens.save(record);
        resetTokens.deleteByUser_Id(user.getId());

        rateLimiter.reset(rateKey);
        rateLimiter.reset(resolveClientIp(request) + ":" + user.getEmail().toLowerCase(Locale.ROOT));

        return ResponseEntity.ok(Map.of(
                "message", "Password has been reset successfully. You can now sign in with your new password."
        ));
    }

    private String resolveLoginEmail(String identifier) {
        if (identifier.contains("@")) return identifier;
        return users.findFirstByNetIdIgnoreCase(identifier)
                .map(u -> u.getEmail().toLowerCase(Locale.ROOT))
                .orElseGet(() -> {
                    String primaryDomain = Arrays.stream(allowedDomainsRaw.split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .findFirst()
                            .orElse("");
                    return primaryDomain.isEmpty() ? identifier : (identifier + "@" + primaryDomain.toLowerCase(Locale.ROOT));
                });
    }

    private static String generateSecureToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private boolean isAllowedEmail(String email) {
        if (isConfiguredAdmin(email)) return true;
        if (!campusOnly) return email.contains("@");
        return Arrays.stream(allowedDomainsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .anyMatch(domain -> email.endsWith("@" + domain.toLowerCase(Locale.ROOT)));
    }

    private boolean isConfiguredAdmin(String email) {
        return Arrays.stream(adminEmailsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .anyMatch(adm -> adm.equalsIgnoreCase(email));
    }

    public static String extractNetId(String email) {
        int at = email.indexOf('@');
        return at > 0 ? email.substring(0, at) : email;
    }

    public static Map<String, Object> toUserMap(User user) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", user.getId());
        map.put("name", user.getName());
        map.put("email", user.getEmail());
        map.put("role", user.getRole());
        map.put("registerNumber", user.getRegisterNumber());
        map.put("netId", user.getNetId() != null ? user.getNetId() : extractNetId(user.getEmail()));
        map.put("department", user.getDepartment());
        map.put("hostelOrBlock", user.getHostelOrBlock());
        map.put("phone", user.getPhone());
        map.put("active", user.getActive());
        return map;
    }

    private static String safeTrim(String val) {
        return val == null ? "" : val.trim();
    }

    private static String resolveClientIp(HttpServletRequest req) {
        // Relies on server.forward-headers-strategy=framework for trusted proxies rather than spoofable raw X-Forwarded-For
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "unknown";
    }

    public static String validateStrongPassword(String password, String email) {
        if (password == null || password.length() < 8 || password.length() > 128) {
            return "Password must be 8-128 characters and include uppercase, lowercase, a number, and a special character.";
        }
        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;
        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            if (Character.isWhitespace(ch)) {
                return "Password cannot contain spaces or whitespace.";
            } else if (Character.isUpperCase(ch)) {
                hasUpper = true;
            } else if (Character.isLowerCase(ch)) {
                hasLower = true;
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            } else {
                hasSpecial = true;
            }
        }
        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            return "Weak password: include at least 1 uppercase letter, 1 lowercase letter, 1 number, and 1 special character.";
        }
        if (email != null && !email.isBlank()) {
            String lowerPwd = password.toLowerCase(Locale.ROOT);
            String netId = extractNetId(email.toLowerCase(Locale.ROOT));
            if (lowerPwd.equals(email.toLowerCase(Locale.ROOT)) || (!netId.isEmpty() && lowerPwd.contains(netId) && netId.length() >= 4)) {
                return "Password cannot contain your campus email or NetID.";
            }
        }
        return null;
    }

    private boolean isOldPassword(User user, String rawNewPassword) {
        if (user.getPassword() != null && encoder.matches(rawNewPassword, user.getPassword())) {
            return true;
        }
        for (PasswordHistory h : passwordHistory.findByUser_IdOrderByCreatedAtDesc(user.getId())) {
            if (encoder.matches(rawNewPassword, h.getPasswordHash())) {
                return true;
            }
        }
        return false;
    }

    private void ensureCurrentPasswordRecorded(User user) {
        if (user.getPassword() != null && !user.getPassword().isBlank()
                && !passwordHistory.existsByUser_Id(user.getId())) {
            passwordHistory.save(new PasswordHistory(user, user.getPassword()));
        }
    }

    private void recordPasswordHistory(User user, String encodedHash) {
        passwordHistory.save(new PasswordHistory(user, encodedHash));
    }
}
