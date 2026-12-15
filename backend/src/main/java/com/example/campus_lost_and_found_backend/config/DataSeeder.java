package com.example.campus_lost_and_found_backend.config;

import com.example.campus_lost_and_found_backend.util.CampusZoneCatalog;
import com.example.campus_lost_and_found_backend.model.*;
import com.example.campus_lost_and_found_backend.repository.ClaimRepository;
import com.example.campus_lost_and_found_backend.repository.ItemRepository;
import com.example.campus_lost_and_found_backend.repository.PasswordHistoryRepository;
import com.example.campus_lost_and_found_backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

@Component
@Profile("!test")
public class DataSeeder implements CommandLineRunner {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final ItemRepository itemRepository;
    private final ClaimRepository claimRepository;
    private final PasswordHistoryRepository passwordHistoryRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final String bootstrapPassword;

    public DataSeeder(
            UserRepository userRepository,
            ItemRepository itemRepository,
            ClaimRepository claimRepository,
            PasswordHistoryRepository passwordHistoryRepository,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate,
            @Value("${app.auth.bootstrap-password:}") String bootstrapPassword
    ) {
        this.userRepository = userRepository;
        this.itemRepository = itemRepository;
        this.claimRepository = claimRepository;
        this.passwordHistoryRepository = passwordHistoryRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.bootstrapPassword = bootstrapPassword;
    }

    @Override
    public void run(String... args) {
        try {
            jdbcTemplate.execute("ALTER TABLE items MODIFY COLUMN category VARCHAR(40), MODIFY COLUMN status VARCHAR(40)");
            jdbcTemplate.execute("ALTER TABLE claims MODIFY COLUMN status VARCHAR(40)");
            jdbcTemplate.execute("UPDATE users SET active = 1 WHERE active IS NULL");
        } catch (Exception ignored) {}

        List<User> existingUsers = userRepository.findAll();
        for (User u : existingUsers) {
            boolean dirty = false;
            if ((u.getNetId() == null || u.getNetId().isBlank()) && u.getEmail() != null && u.getEmail().contains("@")) {
                u.setNetId(u.getEmail().substring(0, u.getEmail().indexOf('@')));
                dirty = true;
            }
            if ("campuslostnfound@gmail.com".equalsIgnoreCase(u.getEmail())) {
                if (!"ADMIN".equalsIgnoreCase(u.getRole())) {
                    u.setRole("ADMIN");
                    dirty = true;
                }
                if (u.getDepartment() == null || u.getDepartment().isBlank()) {
                    u.setDepartment("Campus Security & Student Affairs");
                    dirty = true;
                }
                if (u.getHostelOrBlock() == null || u.getHostelOrBlock().isBlank()) {
                    u.setHostelOrBlock("Academic Building Helpdesk");
                    dirty = true;
                }
            } else if ("dr6906@srmist.edu.in".equalsIgnoreCase(u.getEmail())) {
                dirty |= normalizeStudentProfile(u, "DIMPUL R", "RA2411004010419", "Electronics & Communication (ECE)");
            } else if ("jt1190@srmist.edu.in".equalsIgnoreCase(u.getEmail())) {
                dirty |= normalizeStudentProfile(u, "JAHNAVI THOTA", "RA2411003011308", "Computer Science & Engineering (CSE)");
            } else if ("dp8947@srmist.edu.in".equalsIgnoreCase(u.getEmail())) {
                dirty |= normalizeStudentProfile(u, "DHARSHINI PRAVEEN KUMAR", "RA2411003011301", "Computer Science & Engineering (CSE)");
            } else if ("vg1894@srmist.edu.in".equalsIgnoreCase(u.getEmail())) {
                dirty |= normalizeStudentProfile(u, "VARSHAA GOPI", "RA2411003011306", "Computer Science & Engineering (CSE)");
            }
            if (u.getPassword() != null && "GOOGLE_OAUTH".equalsIgnoreCase(u.getPassword().trim())) {
                u.setPassword(passwordEncoder.encode(resolveBootstrapPassword()));
                dirty = true;
            }
            if (dirty) userRepository.save(u);
        }

        User admin = userRepository.findByEmailIgnoreCase("campuslostnfound@gmail.com").orElseGet(() -> {
            User a = new User();
            a.setName("Campus Lost & Found");
            a.setEmail("campuslostnfound@gmail.com");
            a.setPassword(passwordEncoder.encode(resolveBootstrapPassword()));
            a.setRole("ADMIN");
            a.setNetId("campuslostnfound");
            a.setDepartment("Campus Security & Student Affairs");
            a.setHostelOrBlock("Academic Building Helpdesk");
            a.setActive(true);
            return userRepository.save(a);
        });

        List<User> allUsers = userRepository.findAll();
        for (User u : allUsers) {
            if (u.getPassword() != null && !u.getPassword().isBlank()
                    && !passwordHistoryRepository.existsByUser_Id(u.getId())) {
                passwordHistoryRepository.save(new PasswordHistory(u, u.getPassword()));
            }
        }
        List<User> students = allUsers.stream()
                .filter(u -> Boolean.TRUE.equals(u.getActive()) && !"ADMIN".equalsIgnoreCase(u.getRole()))
                .toList();

        User primaryReporter = pickUser(students, "vp2957", 0, admin);
        User jahnavi = pickUser(students, "jt1190", 1, admin);
        User dimpul = pickUser(students, "dr6906", 2, primaryReporter);
        User dharshini = pickUser(students, "dp8947", 3, jahnavi);
        User varshaa = pickUser(students, "vg1894", 4, dharshini);

        if (itemRepository.count() == 0) {
            seedItem("Apple AirPods Max (Silver) + Smart Case",
                    "Silver over-ear AirPods Max headphones found alongside their white Smart Case on the back row bench after an evening lecture.",
                    "Tech Park (TP1) 5th Floor Seminar Hall",
                    "Tech Park (TP1)",
                    "Tech Park Lobby Reception",
                    "DEPOSITED_AT_DESK", false,
                    "Tell me the Bluetooth device name or tiny mark on the earcup",
                    "/uploads/item-airpods-max.webp",
                    ItemCategory.ELECTRONICS, ItemStatus.FOUND, varshaa, 1);

            seedItem("Blue Apple iPhone 12",
                    "Glossy dark blue iPhone (dual rear camera, no case) picked up from a table near the juice counter during lunch hour.",
                    "Java Green Food Court Billing Counter",
                    "Java Green",
                    "Java Green Security Kiosk",
                    "DEPOSITED_AT_DESK", true,
                    "Describe your lockscreen wallpaper or unlock the phone at pickup",
                    "/uploads/item-blue-iphone.jpg",
                    ItemCategory.ELECTRONICS, ItemStatus.FOUND, admin, 3);

            seedItem("Oxidized Silver Chandbali Earring (Pair Lost)",
                    "Lost the matching pair of this oxidized silver chandbali earring with red hanging beads at the ground beside Vendhar Square (front of TP2) during Diwali night celebration.",
                    "Central Ground (Beside Vendhar Square, Front of TP2)",
                    "Sports Ground",
                    null,
                    "WITH_FINDER", false,
                    null,
                    "/uploads/item-diwali-earring.jpg",
                    ItemCategory.ACCESSORIES, ItemStatus.LOST, dimpul, 5);

            seedItem("Apple AirPods Pro in White Charging Case",
                    "Left my Apple AirPods Pro in their white charging case on a lecture hall desk in UB right after afternoon class. Both earbuds were inside.",
                    "University Building (UB) 6th Floor Classroom",
                    "University Building (UB)",
                    null,
                    "WITH_FINDER", true,
                    null,
                    "/uploads/item-airpods-pro.jpg",
                    ItemCategory.ELECTRONICS, ItemStatus.LOST, dimpul, 7);

            seedItem("Classmate Long Notebook (Kayak Cover)",
                    "Lost my orange-and-blue Classmate long notebook (Kayak cover) containing handwritten lecture notes in the Central Library 2nd Floor quiet reading hall.",
                    "Central Library 2nd Floor Quiet Zone",
                    "Central Library",
                    null,
                    "WITH_FINDER", false,
                    null,
                    "/uploads/item-classmate-notebook.jpg",
                    ItemCategory.BOOKS_NOTES, ItemStatus.LOST, primaryReporter, 11);

            seedItem("Black Kuikma Sports Shorts (Laundry Delivery)",
                    "Found a pair of black Kuikma athletic shorts (white side emblem) along with my laundry delivery from M Block / Vanga Laundry. Reach out or claim with size details.",
                    "M Block / Vanga Laundry Delivery",
                    "Kopperundevi (M Block)",
                    null,
                    "WITH_FINDER", false,
                    "Tell me the shorts size / inside tag or laundry slip number",
                    "/uploads/item-black-shorts.jpg",
                    ItemCategory.CLOTHING, ItemStatus.FOUND, primaryReporter, 16);
        } else {
            syncLegacySeededItems(primaryReporter);
            distributeItemsAcrossUsers(admin, primaryReporter, jahnavi, dimpul, varshaa);
        }

        ensureMatchedAirPodsPair(jahnavi);
        ensureDarshiniCalculatorItem(dharshini);
        seedAndSpreadClaims(admin, primaryReporter, dimpul, dharshini, varshaa);
    }

    private static User pickUser(List<User> students, String netIdOrEmailHint, int indexFallback, User fallback) {
        for (User u : students) {
            if ((u.getNetId() != null && u.getNetId().equalsIgnoreCase(netIdOrEmailHint))
                    || (u.getEmail() != null && u.getEmail().toLowerCase().contains(netIdOrEmailHint.toLowerCase()))) {
                return u;
            }
        }
        if (!students.isEmpty()) {
            return students.get(indexFallback % students.size());
        }
        return fallback;
    }

    private static boolean normalizeStudentProfile(User u, String cleanName, String regNo, String dept) {
        boolean changed = false;
        if (u.getName() == null || u.getName().isBlank() || u.getName().contains("(RA")) {
            u.setName(cleanName);
            changed = true;
        }
        if (u.getRegisterNumber() == null || u.getRegisterNumber().isBlank()) {
            u.setRegisterNumber(regNo);
            changed = true;
        }
        if (u.getDepartment() == null || u.getDepartment().isBlank()) {
            u.setDepartment(dept);
            changed = true;
        }
        return changed;
    }

    private void distributeItemsAcrossUsers(User admin, User vishalini, User jahnavi, User dimpul, User varshaa) {
        for (Item it : itemRepository.findAll()) {
            String img = it.getImageUrl();
            User desiredOwner = null;
            if ("/uploads/item-airpods-pro-found.jpg".equals(img)) {
                desiredOwner = jahnavi;
            } else if ("/uploads/item-airpods-max.webp".equals(img)) {
                desiredOwner = varshaa;
            } else if ("/uploads/item-blue-iphone.jpg".equals(img)) {
                desiredOwner = admin;
            } else if ("/uploads/item-diwali-earring.jpg".equals(img)
                    || "/uploads/item-airpods-pro.jpg".equals(img)) {
                desiredOwner = dimpul;
            } else if ("/uploads/item-classmate-notebook.jpg".equals(img)
                    || "/uploads/item-black-shorts.jpg".equals(img)) {
                desiredOwner = vishalini;
            }
            if (desiredOwner != null && (it.getUser() == null
                    || !it.getUser().getEmail().equalsIgnoreCase(desiredOwner.getEmail()))) {
                it.setUser(desiredOwner);
                itemRepository.save(it);
            }
        }
    }

    /**
     * Seed and distribute real database-backed claims across all existing campus accounts.
     */
    private void seedAndSpreadClaims(User admin, User vishalini, User dimpul, User dharshini, User varshaa) {
        List<Item> items = itemRepository.findAllByOrderByCreatedAtDesc();
        if (items.isEmpty()) return;

        // Clean up any accidental self-claim if an item's owner matches its claimant, and keep AirPods Max as FOUND for Varshaa
        Item airpodsMax = items.stream()
                .filter(i -> "/uploads/item-airpods-max.webp".equals(i.getImageUrl()))
                .findFirst().orElse(null);
        if (airpodsMax != null && airpodsMax.getUser() != null) {
            List<Claim> maxClaims = claimRepository.findByItem_IdOrderByCreatedAtDesc(airpodsMax.getId());
            boolean removedSelfOrSeeded = false;
            for (Claim c : maxClaims) {
                if (c.getClaimant() != null && c.getClaimant().getEmail().equalsIgnoreCase(airpodsMax.getUser().getEmail())) {
                    claimRepository.delete(c);
                    removedSelfOrSeeded = true;
                }
            }
            if (removedSelfOrSeeded && airpodsMax.getStatus() == ItemStatus.CLAIMED) {
                airpodsMax.setStatus(ItemStatus.FOUND);
                airpodsMax.setUpdatedAt(LocalDateTime.now().minusMinutes(15));
                itemRepository.save(airpodsMax);
            }
        }

        // Vishalini's Black Kuikma Sports Shorts reunited with Dharshini -> puts Vishalini at #1 on Top Campus Helpers (4 pts)
        Item blackShorts = items.stream()
                .filter(i -> "/uploads/item-black-shorts.jpg".equals(i.getImageUrl()))
                .findFirst().orElse(null);
        if (blackShorts != null && blackShorts.getUser() != null) {
            List<Claim> shortsClaims = claimRepository.findByItem_IdOrderByCreatedAtDesc(blackShorts.getId());
            if (shortsClaims.isEmpty() && !blackShorts.getUser().getEmail().equalsIgnoreCase(dharshini.getEmail())) {
                Claim shortsClaim = new Claim();
                shortsClaim.setItem(blackShorts);
                shortsClaim.setClaimant(dharshini);
                shortsClaim.setDescription("Those swapped black Kuikma shorts are mine from M Block / Vanga Laundry Tuesday delivery.");
                shortsClaim.setVerificationAnswer("Size L inside waistband tag, laundry bundle slip #412.");
                shortsClaim.setStatus(ClaimStatus.APPROVED);
                shortsClaim.setHandoverCode("CLF-3184");
                shortsClaim.setReviewerNote("Verified laundry batch slip; ready for pickup in M Block.");
                shortsClaim.setResolvedAt(LocalDateTime.now().minusMinutes(20));
                claimRepository.save(shortsClaim);

                if (blackShorts.getStatus() == ItemStatus.FOUND) {
                    blackShorts.setStatus(ItemStatus.CLAIMED);
                    blackShorts.setUpdatedAt(LocalDateTime.now().minusMinutes(20));
                    itemRepository.save(blackShorts);
                }
            } else {
                for (Claim existing : shortsClaims) {
                    if (existing.getStatus() == ClaimStatus.PENDING) {
                        existing.setStatus(ClaimStatus.APPROVED);
                        existing.setHandoverCode("CLF-3184");
                        existing.setReviewerNote("Verified laundry batch slip; ready for pickup in M Block.");
                        existing.setResolvedAt(LocalDateTime.now().minusMinutes(20));
                        claimRepository.save(existing);

                        if (blackShorts.getStatus() == ItemStatus.FOUND) {
                            blackShorts.setStatus(ItemStatus.CLAIMED);
                            blackShorts.setUpdatedAt(LocalDateTime.now().minusMinutes(20));
                            itemRepository.save(blackShorts);
                        }
                    }
                }
            }
        }

        Item iphone = items.stream()
                .filter(i -> "/uploads/item-blue-iphone.jpg".equals(i.getImageUrl()) && i.getStatus() == ItemStatus.FOUND)
                .findFirst().orElse(null);
        if (iphone != null && claimRepository.findByItem_IdOrderByCreatedAtDesc(iphone.getId()).isEmpty()
                && iphone.getUser() != null
                && !iphone.getUser().getEmail().equalsIgnoreCase(varshaa.getEmail())) {
            Claim iphoneClaim = new Claim();
            iphoneClaim.setItem(iphone);
            iphoneClaim.setClaimant(varshaa);
            iphoneClaim.setDescription("Dropped my dark blue iPhone 12 (no back cover) near the Java Green juice counter table around lunch.");
            iphoneClaim.setVerificationAnswer("Lockscreen shows a dark blue geometric wallpaper and I can unlock via Face ID/passcode at kiosk.");
            iphoneClaim.setStatus(ClaimStatus.PENDING);
            claimRepository.save(iphoneClaim);
        }

        Item foundAirPods = items.stream()
                .filter(i -> "/uploads/item-airpods-pro-found.jpg".equals(i.getImageUrl()) && i.getStatus() == ItemStatus.FOUND)
                .findFirst().orElse(null);
        if (foundAirPods != null && claimRepository.findByItem_IdOrderByCreatedAtDesc(foundAirPods.getId()).isEmpty()
                && foundAirPods.getUser() != null
                && !foundAirPods.getUser().getEmail().equalsIgnoreCase(dimpul.getEmail())) {
            Claim airpodsClaim = new Claim();
            airpodsClaim.setItem(foundAirPods);
            airpodsClaim.setClaimant(dimpul);
            airpodsClaim.setDescription("These match my lost AirPods Pro from UB 6th Floor Classroom — left my case right beside the aisle seat.");
            airpodsClaim.setVerificationAnswer("Paired Bluetooth name is Dimpul's AirPods Pro and the hinge has a faint scuff mark.");
            airpodsClaim.setStatus(ClaimStatus.PENDING);
            claimRepository.save(airpodsClaim);
        }

        Item notebook = items.stream()
                .filter(i -> "/uploads/item-classmate-notebook.jpg".equals(i.getImageUrl()) && i.getStatus() == ItemStatus.LOST)
                .findFirst().orElse(null);
        if (notebook != null && claimRepository.findByItem_IdOrderByCreatedAtDesc(notebook.getId()).isEmpty()
                && notebook.getUser() != null
                && !notebook.getUser().getEmail().equalsIgnoreCase(admin.getEmail())) {
            Claim librarySighting = new Claim();
            librarySighting.setItem(notebook);
            librarySighting.setClaimant(admin);
            librarySighting.setDescription("Central Library 2nd floor circulation desk turned in an unclaimed orange-and-blue Classmate Kayak notebook matching your notes.");
            librarySighting.setVerificationAnswer("Held at Central Library Circulation & Baggage Counter — check index page subject to confirm.");
            librarySighting.setStatus(ClaimStatus.PENDING);
            claimRepository.save(librarySighting);
        }
    }

    private void ensureDarshiniCalculatorItem(User dharshini) {
        List<Item> all = itemRepository.findAll();
        boolean exists = all.stream()
                .anyMatch(i -> "/uploads/item-casio-calculator.jpg".equals(i.getImageUrl()));
        if (exists) return;

        seedItem("Casio fx-991EX ClassWiz Scientific Calculator",
                "Found a black Casio fx-991EX ClassWiz scientific calculator left on a wooden bench in CRC Room 302 after the morning math exam.",
                "CRC (Classroom Complex) Room 302",
                "CRC",
                "CRC Ground Floor Desk",
                "DEPOSITED_AT_DESK", false,
                "Tell me the initials written inside the slide-on cover or mode setting",
                "/uploads/item-casio-calculator.jpg",
                ItemCategory.ELECTRONICS, ItemStatus.FOUND, dharshini, 4);
    }

    /**
     * Ensures a 90%+ matching FOUND counterpart (different camera angle) exists for the LOST AirPods Pro in UB.
     */
    private void ensureMatchedAirPodsPair(User finder) {
        List<Item> all = itemRepository.findAll();
        boolean alreadyExists = all.stream()
                .anyMatch(i -> "/uploads/item-airpods-pro-found.jpg".equals(i.getImageUrl()));
        if (alreadyExists) return;

        Item lostAirPods = all.stream()
                .filter(i -> "/uploads/item-airpods-pro.jpg".equals(i.getImageUrl()))
                .findFirst()
                .orElse(null);

        LocalDate matchDate = (lostAirPods != null && lostAirPods.getIncidentDate() != null)
                ? lostAirPods.getIncidentDate()
                : LocalDate.now();
        var zone = CampusZoneCatalog.findByIdOrName("University Building (UB)");
        double lat = zone != null ? zone.lat() : CampusZoneCatalog.CAMPUS_CENTER_LAT;
        double lng = zone != null ? zone.lng() : CampusZoneCatalog.CAMPUS_CENTER_LNG;

        Item foundPair = new Item();
        foundPair.setTitle("Found Apple AirPods Pro in White Charging Case (UB)");
        foundPair.setDescription("Picked up white Apple AirPods Pro in charging case with both earbuds inside on a lecture hall desk in UB 6th floor classroom after afternoon class.");
        foundPair.setLocation("University Building (UB) 6th Floor Classroom");
        foundPair.setCampusZone("University Building (UB)");
        foundPair.setLatitude(lat);
        foundPair.setLongitude(lng);
        foundPair.setHandoverSpot("UB Ground Floor Security & Helpdesk");
        foundPair.setCustodyStatus("DEPOSITED_AT_DESK");
        foundPair.setUrgent(true);
        foundPair.setVerificationHint("Tell me the paired Bluetooth name or tiny mark on the charging case");
        foundPair.setImageUrl("/uploads/item-airpods-pro-found.jpg");
        foundPair.setIncidentDate(matchDate);
        foundPair.setCategory(ItemCategory.ELECTRONICS);
        foundPair.setStatus(ItemStatus.FOUND);
        foundPair.setUser(finder);
        foundPair.setViewCount(0L);
        foundPair.setCreatedAt(LocalDateTime.now().minusHours(2));
        foundPair.setUpdatedAt(LocalDateTime.now().minusHours(2));
        itemRepository.save(foundPair);
    }

    /**
     * One-time idempotent sync for the two seeded showcase items whose direction/copy changed.
     */
    private void syncLegacySeededItems(User primaryReporter) {
        for (Item existing : itemRepository.findAll()) {
            if ("/uploads/item-classmate-notebook.jpg".equals(existing.getImageUrl())
                    && existing.getStatus() == ItemStatus.FOUND
                    && existing.getDescription() != null
                    && existing.getDescription().startsWith("Unclaimed orange-and-blue Classmate notebook")) {
                existing.setTitle("Classmate Long Notebook (Kayak Cover)");
                existing.setDescription("Lost my orange-and-blue Classmate long notebook (Kayak cover) containing handwritten lecture notes in the Central Library 2nd Floor quiet reading hall.");
                existing.setHandoverSpot(null);
                existing.setVerificationHint(null);
                existing.setCustodyStatus("WITH_FINDER");
                existing.setStatus(ItemStatus.LOST);
                existing.setUser(primaryReporter);
                existing.setUpdatedAt(LocalDateTime.now());
                itemRepository.save(existing);
            } else if ("/uploads/item-black-shorts.jpg".equals(existing.getImageUrl())
                    && existing.getStatus() == ItemStatus.LOST
                    && "Black Kuikma Sports Shorts (Laundry Mix-Up)".equals(existing.getTitle())) {
                existing.setTitle("Black Kuikma Sports Shorts (Laundry Delivery)");
                existing.setDescription("Found a pair of black Kuikma athletic shorts (white side emblem) along with my laundry delivery from M Block / Vanga Laundry. Reach out or claim with size details.");
                existing.setLocation("M Block / Vanga Laundry Delivery");
                existing.setHandoverSpot(null);
                existing.setVerificationHint("Tell me the shorts size / inside tag or laundry slip number");
                existing.setCustodyStatus("WITH_FINDER");
                existing.setStatus(ItemStatus.FOUND);
                existing.setUpdatedAt(LocalDateTime.now());
                itemRepository.save(existing);
            }
        }
    }

    private void seedItem(
            String title,
            String desc,
            String location,
            String zone,
            String handover,
            String custodyStatus,
            boolean urgent,
            String hint,
            String imageUrl,
            ItemCategory cat,
            ItemStatus status,
            User user,
            int hoursAgo
    ) {
        var matchedZone = CampusZoneCatalog.findByIdOrName(zone);
        double lat = matchedZone != null ? matchedZone.lat() : CampusZoneCatalog.CAMPUS_CENTER_LAT;
        double lng = matchedZone != null ? matchedZone.lng() : CampusZoneCatalog.CAMPUS_CENTER_LNG;
        Item item = new Item();
        item.setTitle(title);
        item.setDescription(desc);
        item.setLocation(location);
        item.setCampusZone(zone);
        item.setLatitude(lat);
        item.setLongitude(lng);
        item.setHandoverSpot(handover);
        item.setCustodyStatus(custodyStatus);
        item.setUrgent(urgent);
        item.setVerificationHint(hint);
        item.setImageUrl(imageUrl);
        item.setIncidentDate(LocalDate.now());
        item.setCategory(cat);
        item.setStatus(status);
        item.setUser(user);
        item.setViewCount(0L);
        item.setCreatedAt(LocalDateTime.now().minusHours(hoursAgo));
        item.setUpdatedAt(LocalDateTime.now().minusHours(hoursAgo));
        itemRepository.save(item);
    }

    private String resolveBootstrapPassword() {
        if (bootstrapPassword != null && !bootstrapPassword.isBlank()) {
            return bootstrapPassword.trim();
        }
        byte[] bytes = new byte[18];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
