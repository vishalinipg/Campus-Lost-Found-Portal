package com.example.campus_lost_and_found_backend.controller;

import com.example.campus_lost_and_found_backend.model.Item;
import com.example.campus_lost_and_found_backend.model.ItemStatus;
import com.example.campus_lost_and_found_backend.repository.ItemRepository;
import com.example.campus_lost_and_found_backend.util.CampusZoneCatalog;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

@RestController
@RequestMapping("/api/campus")
public class CampusController {

    private final ItemRepository itemRepository;

    public CampusController(ItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    @GetMapping("/zones")
    public Map<String, Object> getZones() {
        return Map.of(
                "campus", "Main Campus",
                "center", Map.of("lat", CampusZoneCatalog.CAMPUS_CENTER_LAT, "lng", CampusZoneCatalog.CAMPUS_CENTER_LNG),
                "zones", CampusZoneCatalog.toMapList(),
                "departments", CampusZoneCatalog.DEPARTMENTS
        );
    }

    @GetMapping("/desks")
    public List<Map<String, Object>> getHandoverDesks() {
        List<Item> deposited = itemRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(i -> i.getStatus() == ItemStatus.FOUND && "DEPOSITED_AT_DESK".equalsIgnoreCase(i.getCustodyStatus()))
                .toList();

        Map<String, Map<String, Object>> deskMap = new LinkedHashMap<>();
        for (CampusZoneCatalog.CampusZone z : CampusZoneCatalog.ZONES) {
            String desk = z.handoverDesk();
            deskMap.computeIfAbsent(desk, k -> {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("deskName", desk);
                d.put("zoneCategory", z.category());
                d.put("lat", z.lat());
                d.put("lng", z.lng());
                d.put("zones", new ArrayList<String>());
                d.put("items", new ArrayList<Map<String, Object>>());
                return d;
            });
            @SuppressWarnings("unchecked")
            List<String> zones = (List<String>) deskMap.get(desk).get("zones");
            if (!zones.contains(z.shortName())) zones.add(z.shortName());
        }

        for (Item item : deposited) {
            String targetDesk = item.getHandoverSpot();
            Map<String, Object> entry = targetDesk != null ? deskMap.get(targetDesk) : null;
            if (entry == null && item.getCampusZone() != null) {
                CampusZoneCatalog.CampusZone z = CampusZoneCatalog.findByIdOrName(item.getCampusZone());
                if (z != null) entry = deskMap.get(z.handoverDesk());
            }
            if (entry != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> list = (List<Map<String, Object>>) entry.get("items");
                list.add(Map.of(
                        "id", item.getId(),
                        "title", item.getTitle(),
                        "category", item.getCategory() != null ? item.getCategory().name() : "OTHER",
                        "campusZone", item.getCampusZone() != null ? item.getCampusZone() : "Main Campus"
                ));
            }
        }

        return deskMap.values().stream()
                .peek(d -> {
                    @SuppressWarnings("unchecked")
                    List<?> items = (List<?>) d.get("items");
                    d.put("depositedCount", items.size());
                })
                .sorted((a, b) -> Integer.compare((Integer) b.get("depositedCount"), (Integer) a.get("depositedCount")))
                .toList();
    }
}
