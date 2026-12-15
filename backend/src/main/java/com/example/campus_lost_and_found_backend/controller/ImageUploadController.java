package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.security.LoginRateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping({"/upload", "/api/upload"})
public class ImageUploadController {

    private static final String UPLOAD_DIR = System.getProperty("user.dir") + File.separator + "uploads" + File.separator;
    private static final Set<String> ALLOWED_EXT = Set.of("png", "jpg", "jpeg", "webp", "gif");

    private final LoginRateLimiter rateLimiter;

    public ImageUploadController(LoginRateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/image")
    public ResponseEntity<Map<String, String>> uploadImage(@RequestParam("file") MultipartFile file, Authentication auth) {
        String key = "upload:" + (auth != null ? auth.getName().toLowerCase(Locale.ROOT) : "anon");
        if (rateLimiter.isBlocked(key, 20, 300)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("error", "Too many image uploads. Please wait a few minutes."));
        }
        rateLimiter.recordAttempt(key, 300);
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Please select an image file."));
        }

        String contentType = file.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
            return ResponseEntity.badRequest().body(Map.of("error", "File must be a valid image."));
        }

        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "upload.jpg";
        String cleanBase = new File(original).getName().replaceAll("[^a-zA-Z0-9._-]", "_");
        int dot = cleanBase.lastIndexOf('.');
        String ext = dot >= 0 ? cleanBase.substring(dot + 1).toLowerCase(Locale.ROOT) : "";

        if (!ALLOWED_EXT.contains(ext)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Unsupported file type. Allowed formats: PNG, JPG, JPEG, WEBP, GIF."
            ));
        }

        try {
            if (!hasValidImageSignature(file, ext)) {
                return ResponseEntity.badRequest().body(Map.of(
                        "error", "Invalid or corrupted image content."
                ));
            }

            File dir = new File(UPLOAD_DIR).getCanonicalFile();
            if (!dir.exists()) dir.mkdirs();

            String fileName = UUID.randomUUID() + "_" + cleanBase;
            File dest = new File(dir, fileName).getCanonicalFile();

            Path basePath = dir.toPath().normalize();
            Path destPath = dest.toPath().normalize();
            if (!destPath.startsWith(basePath)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Invalid upload path."));
            }

            file.transferTo(dest);
            return ResponseEntity.ok(Map.of("url", "/uploads/" + fileName));
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Upload failed: " + e.getMessage()));
        }
    }

    private static boolean hasValidImageSignature(MultipartFile file, String ext) throws IOException {
        byte[] header = new byte[12];
        try (InputStream in = file.getInputStream()) {
            int read = in.read(header);
            if (read < 4) return false;
        }
        return switch (ext) {
            case "png" -> (header[0] & 0xFF) == 0x89 && header[1] == 'P' && header[2] == 'N' && header[3] == 'G';
            case "jpg", "jpeg" -> (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF;
            case "gif" -> header[0] == 'G' && header[1] == 'I' && header[2] == 'F' && header[3] == '8';
            case "webp" -> header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                    && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P';
            default -> false;
        };
    }
}
