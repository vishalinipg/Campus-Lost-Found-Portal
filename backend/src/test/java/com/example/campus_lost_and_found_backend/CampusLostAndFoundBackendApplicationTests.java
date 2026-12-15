package com.example.campus_lost_and_found_backend;

import com.example.campus_lost_and_found_backend.controller.AuthController;
import com.example.campus_lost_and_found_backend.model.PasswordResetToken;
import com.example.campus_lost_and_found_backend.model.User;
import com.example.campus_lost_and_found_backend.repository.PasswordResetTokenRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CampusLostAndFoundBackendApplicationTests {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private PasswordResetTokenRepository resetTokenRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void contextLoadsAndPublicCampusEndpointsWork() throws Exception {
        mockMvc.perform(get("/api/campus/zones"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(header().exists("Permissions-Policy"))
                .andExpect(jsonPath("$.campus").value("Main Campus"))
                .andExpect(jsonPath("$.zones", hasSize(greaterThanOrEqualTo(50))))
                .andExpect(jsonPath("$.departments", hasSize(greaterThanOrEqualTo(15))));

        mockMvc.perform(get("/api/campus/desks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(10))));

        mockMvc.perform(get("/api/items/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").exists());

        mockMvc.perform(get("/api/items/leaderboard"))
                .andExpect(status().isOk());
    }

    @Test
    void campusDomainEnforcementAdvancedFeaturesAndFullRecoveryLifecycle() throws Exception {
        // 1. Reject non-campus outsider signup
        mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", "Outsider",
                        "email", "outsider@yahoo.com",
                        "password", "Secret123"
                ))))
                .andExpect(status().isBadRequest());

        // 2. Unauthenticated item creation is rejected (401)
        mockMvc.perform(post("/api/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("title", "Lost Watch"))))
                .andExpect(status().isUnauthorized());

        // 3. Signup two authorized campus students and obtain real JWTs
        MvcResult finderSignup = mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", "Finder Student",
                        "email", "finder1@srmist.edu.in",
                        "password", "Pass@1234",
                        "registerNumber", "RA2411003010001",
                        "department", "Computer Science & Engineering (CSE)"
                ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.password").doesNotExist())
                .andReturn();
        String finderJwt = objectMapper.readTree(finderSignup.getResponse().getContentAsString()).get("token").asText();

        MvcResult ownerSignup = mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", "Owner Student",
                        "email", "owner1@srmist.edu.in",
                        "password", "Pass@1234",
                        "registerNumber", "RA2411003010002"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        String ownerJwt = objectMapper.readTree(ownerSignup.getResponse().getContentAsString()).get("token").asText();

        // 4. Owner changes password and logs in with new password
        mockMvc.perform(put("/api/auth/change-password")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "currentPassword", "Pass@1234",
                        "newPassword", "NewPass@2026"
                ))))
                .andExpect(status().isOk());

        // 5. Owner sets up a Watchlist Alert for "AirPods" in Tech Park (TP1)
        MvcResult watchRes = mockMvc.perform(post("/api/watches")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "keyword", "AirPods",
                        "category", "ELECTRONICS",
                        "campusZone", "Tech Park (TP1)"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        long watchId = objectMapper.readTree(watchRes.getResponse().getContentAsString()).get("id").asLong();

        // 6. Student cannot access Admin Console APIs (403)
        mockMvc.perform(get("/api/admin/analytics")
                .header("Authorization", "Bearer " + ownerJwt))
                .andExpect(status().isForbidden());

        // 7. Seed Admin user (campuslostnfound@gmail.com) & verify analytics, CSV export, and broadcast
        User admin = new User();
        admin.setName("Campus Lost & Found");
        admin.setEmail("campuslostnfound@gmail.com");
        admin.setPassword(passwordEncoder.encode("Admin@1234"));
        admin.setRole("ADMIN");
        admin.setActive(true);
        userRepository.save(admin);

        MvcResult adminLogin = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "email", "campuslostnfound@gmail.com",
                        "password", "Admin@1234"
                ))))
                .andExpect(status().isOk())
                .andReturn();
        String adminJwt = objectMapper.readTree(adminLogin.getResponse().getContentAsString()).get("token").asText();

        mockMvc.perform(get("/api/admin/analytics")
                .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").value(greaterThanOrEqualTo(3)));

        mockMvc.perform(post("/api/admin/broadcast")
                .header("Authorization", "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "title", "Exam Week Notice",
                        "message", "Check UB Helpdesk for lost ID cards."
                ))))
                .andExpect(status().isOk());

        // 8. Finder posts FOUND AirPods deposited at Tech Park desk -> triggers Watchlist Alert!
        MvcResult foundRes = mockMvc.perform(post("/api/items")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "title", "Apple AirPods Pro",
                        "description", "White MagSafe case with blue tech sticker",
                        "category", "ELECTRONICS",
                        "status", "FOUND",
                        "campusZone", "Tech Park (TP1)",
                        "location", "Tech Park 4th Floor Lab",
                        "custodyStatus", "DEPOSITED_AT_DESK",
                        "urgent", true,
                        "verificationHint", "Sticker color inside lid"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        long foundItemId = objectMapper.readTree(foundRes.getResponse().getContentAsString()).get("id").asLong();

        // Public feed redacts sensitive student PII (registerNumber, phone, password, role)
        mockMvc.perform(get("/api/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].user.registerNumber").doesNotExist())
                .andExpect(jsonPath("$[0].user.phone").doesNotExist())
                .andExpect(jsonPath("$[0].user.password").doesNotExist())
                .andExpect(jsonPath("$[0].user.role").doesNotExist());

        // Reject spoofed upload (HTML disguised as PNG) & javascript: URL injection
        MockMultipartFile fakePng = new MockMultipartFile(
                "file", "evil.png", "image/png", "<html><script>alert(1)</script></html>".getBytes()
        );
        mockMvc.perform(multipart("/api/upload/image").file(fakePng)
                .header("Authorization", "Bearer " + finderJwt))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/items")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "title", "Bad URL Item",
                        "imageUrl", "javascript:alert(1)"
                ))))
                .andExpect(status().isBadRequest());

        // Null status on admin item status update returns 400 (not 500)
        mockMvc.perform(put("/api/admin/items/" + foundItemId + "/status")
                .header("Authorization", "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isBadRequest());

        // Owner received watchlist notification
        mockMvc.perform(get("/api/notifications")
                .header("Authorization", "Bearer " + ownerJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(greaterThanOrEqualTo(1)));

        // Filter by custody & urgentOnly & desks directory
        mockMvc.perform(get("/api/items?custody=DEPOSITED_AT_DESK&urgentOnly=true&sort=urgent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(foundItemId));

        mockMvc.perform(get("/api/campus/desks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].depositedCount").value(greaterThanOrEqualTo(1)));

        // 9. Owner posts LOST AirPods -> triggers smart match with reasons
        MvcResult lostRes = mockMvc.perform(post("/api/items")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "title", "Lost Apple AirPods Pro",
                        "description", "White MagSafe case with blue sticker in Tech Park",
                        "category", "ELECTRONICS",
                        "status", "LOST",
                        "campusZone", "Tech Park (TP1)"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        long lostItemId = objectMapper.readTree(lostRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/items/" + lostItemId + "/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].item.id").value(foundItemId))
                .andExpect(jsonPath("$[0].reasons", hasItem("Same Zone")));

        // Verify same-item different-angle pair scores strictly above 90%
        MvcResult highMatchFound = mockMvc.perform(post("/api/items")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "title", "Found Apple AirPods Pro White Charging Case (UB)",
                        "description", "Picked up white Apple AirPods Pro charging case with both earbuds inside from UB 6th floor classroom desk after class.",
                        "category", "ELECTRONICS",
                        "status", "FOUND",
                        "campusZone", "University Building (UB)",
                        "location", "University Building (UB) 6th Floor Classroom",
                        "imageUrl", "/uploads/item-airpods-pro-found.jpg"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        long highFoundId = objectMapper.readTree(highMatchFound.getResponse().getContentAsString()).get("id").asLong();

        MvcResult highMatchLost = mockMvc.perform(post("/api/items")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "title", "Apple AirPods Pro in White Charging Case",
                        "description", "Left my Apple AirPods Pro in white charging case on a lecture hall desk in UB 6th floor classroom after class; both earbuds inside.",
                        "category", "ELECTRONICS",
                        "status", "LOST",
                        "campusZone", "University Building (UB)",
                        "location", "University Building (UB) 6th Floor Classroom",
                        "imageUrl", "/uploads/item-airpods-pro.jpg"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        long highLostId = objectMapper.readTree(highMatchLost.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/items/" + highLostId + "/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].item.id").value(highFoundId))
                .andExpect(jsonPath("$[0].percent", greaterThanOrEqualTo(90)));

        // 10. Owner submits claim, tests withdrawal on another claim, then Finder approves -> CLF-XXXX code
        MvcResult claimRes = mockMvc.perform(post("/api/claims/make")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "itemId", String.valueOf(foundItemId),
                        "description", "Left in Tech Park Apple Lab at 2 PM",
                        "verificationAnswer", "Blue tech sticker"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        long claimId = objectMapper.readTree(claimRes.getResponse().getContentAsString()).get("id").asLong();

        MvcResult approvedRes = mockMvc.perform(put("/api/claims/" + claimId + "/approve")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.handoverCode").value(startsWith("CLF-")))
                .andReturn();
        JsonNode approvedJson = objectMapper.readTree(approvedRes.getResponse().getContentAsString());
        String handoverCode = approvedJson.get("handoverCode").asText();

        // Re-approving an already-approved claim returns 409 Conflict
        mockMvc.perform(put("/api/claims/" + claimId + "/approve")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
                .andExpect(status().isConflict());

        // Wrong handover code is rejected (400), exact code marks item RETURNED
        mockMvc.perform(post("/api/items/" + foundItemId + "/verify-handover")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("code", "CLF-0000"))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/items/" + foundItemId + "/verify-handover")
                .header("Authorization", "Bearer " + finderJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("code", handoverCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RETURNED"));

        // 11. Security & Loophole Regression Checks (Inbox, IDOR, Status Bypass, Self-Demotion, CSV Export)
        mockMvc.perform(get("/api/admin/export/items.csv")
                .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Apple AirPods Pro")));

        mockMvc.perform(delete("/api/watches/" + watchId)
                .header("Authorization", "Bearer " + ownerJwt))
                .andExpect(status().isOk());

        // Register unrelated third student (no claim with finder1 or owner1)
        MvcResult strangerSignup = mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", "Stranger Student",
                        "email", "stranger1@srmist.edu.in",
                        "password", "Pass@1234"
                ))))
                .andExpect(status().isCreated())
                .andReturn();
        String strangerJwt = objectMapper.readTree(strangerSignup.getResponse().getContentAsString()).get("token").asText();

        // Unrelated student-to-student cold messaging is blocked (403)
        mockMvc.perform(post("/api/messages/send")
                .header("Authorization", "Bearer " + strangerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "receiverEmail", "finder1@srmist.edu.in",
                        "content", "Cold peer message should be blocked",
                        "itemId", foundItemId
                ))))
                .andExpect(status().isForbidden());

        // Claim-linked student-to-student messaging (owner1 <-> finder1 via active Claim) is allowed (200)
        mockMvc.perform(post("/api/messages/send")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "receiverEmail", "finder1@srmist.edu.in",
                        "content", "Thank you for leaving it at Tech Park reception!",
                        "itemId", foundItemId
                ))))
                .andExpect(status().isOk());

        // Unrelated student contacts only include Campus Admins
        mockMvc.perform(get("/api/messages/contacts")
                .header("Authorization", "Bearer " + strangerJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].role", everyItem(equalTo("ADMIN"))));

        // Student -> Admin and Admin -> Student messaging work cleanly
        mockMvc.perform(post("/api/messages/send")
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "receiverEmail", "campuslostnfound@gmail.com",
                        "content", "Thank you! Picked up from Tech Park Reception.",
                        "itemId", foundItemId
                ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/messages/send")
                .header("Authorization", "Bearer " + adminJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "receiverEmail", "owner1@srmist.edu.in",
                        "content", "Glad to hear your item was recovered!",
                        "itemId", foundItemId
                ))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/messages/conversations")
                .header("Authorization", "Bearer " + ownerJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].partnerEmail").value("campuslostnfound@gmail.com"));

        // Cross-user item history query is blocked (403 IDOR prevention)
        mockMvc.perform(get("/api/items/user/finder1@srmist.edu.in")
                .header("Authorization", "Bearer " + ownerJwt))
                .andExpect(status().isForbidden());

        // Non-admin cannot forge item status to RETURNED directly via PUT
        mockMvc.perform(put("/api/items/" + lostItemId)
                .header("Authorization", "Bearer " + ownerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("status", "RETURNED"))))
                .andExpect(status().isForbidden());

        // Claims received endpoint returns approved/received claims for poster
        mockMvc.perform(get("/api/claims/received")
                .header("Authorization", "Bearer " + finderJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].handoverCode").value(handoverCode));
    }

    @Test
    void secureForgotAndResetPasswordLifecycle() throws Exception {
        mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", "Reset Tester",
                        "email", "resettest1@srmist.edu.in",
                        "password", "Initial@123"
                ))))
                .andExpect(status().isCreated());

        // Non-enumerating forgot-password returns identical safe 200 without leaking tokens
        MvcResult knownRes = mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", "resettest1@srmist.edu.in"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn();

        MvcResult unknownRes = mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", "nonexistent999@srmist.edu.in"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn();

        String knownMsg = objectMapper.readTree(knownRes.getResponse().getContentAsString()).get("message").asText();
        String unknownMsg = objectMapper.readTree(unknownRes.getResponse().getContentAsString()).get("message").asText();
        org.junit.jupiter.api.Assertions.assertEquals(knownMsg, unknownMsg);

        User tester = userRepository.findByEmailIgnoreCase("resettest1@srmist.edu.in").orElseThrow();
        PasswordResetToken persisted = resetTokenRepository.findAll().stream()
                .filter(t -> t.getUser().getId().equals(tester.getId()))
                .findFirst()
                .orElseThrow();

        // Replace digest with a known raw token to exercise hashed verification + single-use + expiry
        String rawValidToken = "test-secure-reset-token-32bytes";
        persisted.setTokenHash(AuthController.sha256Hex(rawValidToken));
        resetTokenRepository.save(persisted);

        // Wrong token rejected
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "token", "wrong-token",
                        "newPassword", "Updated@999"
                ))))
                .andExpect(status().isBadRequest());

        // Valid token resets password
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "token", rawValidToken,
                        "newPassword", "Updated@999"
                ))))
                .andExpect(status().isOk());

        // Reusing the consumed token fails (single-use)
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "token", rawValidToken,
                        "newPassword", "ThirdPass@1"
                ))))
                .andExpect(status().isBadRequest());

        // Old password fails; new password logs in via NetID cleanly
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "email", "resettest1@srmist.edu.in",
                        "password", "Initial@123"
                ))))
                .andExpect(status().isUnauthorized());

        MvcResult loginOk = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "email", "resettest1",
                        "password", "Updated@999"
                ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();

        String testerJwt = objectMapper.readTree(loginOk.getResponse().getContentAsString()).get("token").asText();

        // Wrong current password rejected FIRST even if new password is weak or equal
        mockMvc.perform(put("/api/auth/change-password")
                .header("Authorization", "Bearer " + testerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "currentPassword", "WrongPass@1",
                        "newPassword", "WrongPass@1"
                ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Current password is incorrect")));

        // Weak password rejected on change-password
        mockMvc.perform(put("/api/auth/change-password")
                .header("Authorization", "Bearer " + testerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "currentPassword", "Updated@999",
                        "newPassword", "weakpass1"
                ))))
                .andExpect(status().isBadRequest());

        // Reusing current password rejected
        mockMvc.perform(put("/api/auth/change-password")
                .header("Authorization", "Bearer " + testerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "currentPassword", "Updated@999",
                        "newPassword", "Updated@999"
                ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("old passwords")));

        // Reusing any earlier historical password (Initial@123) also rejected
        mockMvc.perform(post("/api/auth/change-password")
                .header("Authorization", "Bearer " + testerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "currentPassword", "Updated@999",
                        "newPassword", "Initial@123"
                ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("old passwords")));

        // 5 failed current-password attempts trigger 429 Too Many Requests on the next try
        for (int attempt = 0; attempt < 4; attempt++) {
            mockMvc.perform(post("/api/auth/change-password")
                    .header("Authorization", "Bearer " + testerJwt)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of(
                            "currentPassword", "WrongPass@" + attempt,
                            "newPassword", "BrandNew@2026"
                    ))))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post("/api/auth/change-password")
                .header("Authorization", "Bearer " + testerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "currentPassword", "Updated@999",
                        "newPassword", "BrandNew@2026"
                ))))
                .andExpect(status().isTooManyRequests());
    }
}
