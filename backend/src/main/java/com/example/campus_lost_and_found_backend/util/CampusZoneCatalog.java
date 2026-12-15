package com.example.campus_lost_and_found_backend.util;

import java.util.List;
import java.util.Map;

public final class CampusZoneCatalog {

    public record CampusZone(String id, String name, String shortName, double lat, double lng, String handoverDesk, String category) {}

    public static final double CAMPUS_CENTER_LAT = 12.8226;
    public static final double CAMPUS_CENTER_LNG = 80.0438;

    public static final List<String> DEPARTMENTS = List.of(
        "Computer Science & Engineering (CSE)",
        "Software Engineering",
        "Computational Intelligence / AI & ML",
        "Data Science & Business Systems",
        "Electronics & Communication (ECE)",
        "Electrical & Electronics (EEE)",
        "Mechanical Engineering",
        "Aerospace Engineering",
        "Automobile Engineering",
        "Civil Engineering",
        "Chemical Engineering",
        "Biotechnology",
        "Biomedical Engineering",
        "Food Process Engineering",
        "Architecture & Interior Design (SAID)",
        "School of Management (MBA)",
        "School of Law",
        "College of Pharmacy",
        "Dental College & Hospital",
        "Medical College & Health Sciences",
        "Science & Humanities"
    );

    public static final List<CampusZone> ZONES = List.of(
        // ===== Academic Blocks & Research (Verified OpenStreetMap Coordinates) =====
        new CampusZone("UB", "University Building (UB)", "University Building (UB)", 12.823499, 80.042310, "UB Ground Floor Security & Helpdesk", "Academic Blocks"),
        new CampusZone("TECH_PARK_1", "Tech Park (TP1)", "Tech Park (TP1)", 12.824648, 80.045330, "Tech Park Lobby Reception", "Academic Blocks"),
        new CampusZone("TECH_PARK_2", "Tech Park 2 (TP2)", "Tech Park 2 (TP2)", 12.824741, 80.045846, "Tech Park 2 Reception Desk", "Academic Blocks"),
        new CampusZone("CRC", "CRC (Classroom Complex)", "CRC", 12.820650, 80.039150, "CRC Ground Floor Desk", "Academic Blocks"),
        new CampusZone("BEL", "BEL (Basic Engineering Lab)", "BEL", 12.823627, 80.043543, "BEL Ground Floor Attendant Desk", "Academic Blocks"),
        new CampusZone("HI_TECH", "Hi-Tech Block", "Hi-Tech Block", 12.821037, 80.038873, "Hi-Tech Block Lobby Desk", "Academic Blocks"),
        new CampusZone("CV_RAMAN", "Sir C.V. Raman Block", "Sir C.V. Raman Block", 12.825440, 80.044300, "C.V. Raman Research Block Desk", "Academic Blocks"),
        new CampusZone("APJ_KALAM", "Dr. A.P.J. Abdul Kalam Block", "Abdul Kalam Block", 12.820301, 80.038988, "Abdul Kalam Block Desk", "Academic Blocks"),
        new CampusZone("BIO_ENG", "Bio Engineering Block", "Bio Engineering Block", 12.824926, 80.043959, "Bio Engineering Security Desk", "Academic Blocks"),
        new CampusZone("ARCH_BLOCK", "Architecture Block (B.Arch)", "Architecture Block", 12.824245, 80.043948, "Architecture Block Studio Desk", "Academic Blocks"),
        new CampusZone("MECH_BLOCK", "Mechanical Blocks (A–E) & Hangar", "Mechanical Blocks", 12.820593, 80.039653, "Mechanical Block A Security Desk", "Academic Blocks"),
        new CampusZone("AERO_HANGAR", "Aerospace Hangar", "Aerospace Hangar", 12.820224, 80.040124, "Aerospace Hangar Lab Office", "Academic Blocks"),
        new CampusZone("MBA_BLOCK", "MBA Block (School of Management)", "MBA Block", 12.822793, 80.041709, "MBA Block Reception", "Academic Blocks"),
        new CampusZone("LAW_BLOCK", "School of Law Block", "Law Block", 12.823636, 80.044062, "Law Block Ground Floor Desk", "Academic Blocks"),
        new CampusZone("SH_BLOCK", "Science & Humanities Block", "Science & Humanities", 12.819944, 80.039089, "S&H Block Office", "Academic Blocks"),
        new CampusZone("CENTRAL_LIBRARY", "Central Library (UB)", "Central Library", 12.823284, 80.042586, "Library Circulation & Baggage Counter", "Academic Blocks"),
        new CampusZone("TP_GANESAN", "Dr. T.P. Ganesan Auditorium", "T.P. Ganesan Auditorium", 12.824681, 80.046765, "Auditorium Foyer Desk", "Academic Blocks"),

        // ===== Food Courts, Shops & Banks =====
        new CampusZone("JAVA_GREEN", "Java Green Food Court", "Java Green", 12.823315, 80.044450, "Java Green Security Kiosk", "Food Courts & Shops"),
        new CampusZone("VENDHAR_SQUARE", "Vendhar Square", "Vendhar Square", 12.823873, 80.045642, "Vendhar Square Security Post", "Food Courts & Shops"),
        new CampusZone("UB_CANTEEN", "UB Canteen", "UB Canteen", 12.823360, 80.042240, "UB Ground Floor Security Desk", "Food Courts & Shops"),
        new CampusZone("SUBWAY", "Subway (Java Green)", "Subway", 12.823390, 80.044570, "Java Green Security Kiosk", "Food Courts & Shops"),
        new CampusZone("QUEENS_COURT", "Queen's Court & Sunny Days (Java Green)", "Queen's Court / Sunny Days", 12.823240, 80.044330, "Java Green Security Kiosk", "Food Courts & Shops"),
        new CampusZone("ZINGER_BUTTY", "Zinger & Butty (Java Green)", "Zinger & Butty", 12.823420, 80.044390, "Java Green Security Kiosk", "Food Courts & Shops"),
        new CampusZone("DOMINOS", "Domino's Pizza (Vendhar Square)", "Domino's Pizza", 12.823369, 80.045623, "Vendhar Square Security Post", "Food Courts & Shops"),
        new CampusZone("SLICE_OF_LIFE", "Slice of Life (Vendhar Square)", "Slice of Life", 12.823700, 80.045640, "Vendhar Square Security Post", "Food Courts & Shops"),
        new CampusZone("FIVE_STAR_MEAT", "5 Star Chicken & Meat and Eat", "5 Star / Meat and Eat", 12.823550, 80.045630, "Vendhar Square Security Post", "Food Courts & Shops"),
        new CampusZone("TRIANGLE_99CAFE", "Triangle & 99 Cafe (Vendhar Square)", "Triangle / 99 Cafe", 12.824020, 80.045650, "Vendhar Square Security Post", "Food Courts & Shops"),
        new CampusZone("SUPERMARKET", "Main Entrance Supermarket & Food Joint", "Campus Supermarket", 12.822850, 80.043100, "Main Entrance Gate 4 Security", "Food Courts & Shops"),
        new CampusZone("STATIONERY_XEROX", "Stationery & Printout Stores", "Stationery & Printouts", 12.823410, 80.042510, "UB Ground Floor Helpdesk", "Food Courts & Shops"),
        new CampusZone("BANKS_ATMS", "Campus Banks & ATMs (Indian Bank / CUB / HDFC)", "Banks & ATMs", 12.823210, 80.042150, "UB Admin Security Post", "Food Courts & Shops"),

        // ===== Boys Hostels =====
        new CampusZone("PAARI", "Paari Hostel (Block G)", "Paari Hostel (G)", 12.822531, 80.043596, "Paari Hostel Warden Office", "Boys Hostels"),
        new CampusZone("KAARI", "Kaari Hostel (Block H)", "Kaari Hostel (H)", 12.822172, 80.043596, "Kaari Hostel Warden Office", "Boys Hostels"),
        new CampusZone("OORI", "Oori Hostel (Block I)", "Oori Hostel (I)", 12.821821, 80.043693, "Oori Hostel Warden Office", "Boys Hostels"),
        new CampusZone("ADHIYAMAN", "Adhiyaman Hostel (Block J)", "Adhiyaman Hostel (J)", 12.821427, 80.043638, "Adhiyaman Hostel Warden Office", "Boys Hostels"),
        new CampusZone("MANORANJITHAM", "Manoranjitham Hostel (Block K)", "Manoranjitham Hostel (K)", 12.820431, 80.043987, "Manoranjitham Hostel Desk", "Boys Hostels"),
        new CampusZone("NELSON_MANDELA", "Nelson Mandela Hostel", "Nelson Mandela Hostel", 12.821024, 80.043677, "Nelson Mandela Hostel Reception", "Boys Hostels"),
        new CampusZone("SANNASI", "Sannasi Hostel (Blocks A & C)", "Sannasi Hostel (A & C)", 12.821957, 80.044175, "Sannasi Hostel Warden Office", "Boys Hostels"),
        new CampusZone("AGASTHIYAR", "Agasthiyar Hostel", "Agasthiyar Hostel", 12.820679, 80.043626, "Agasthiyar Hostel Desk", "Boys Hostels"),
        new CampusZone("BEGAN", "Began Hostel", "Began Hostel", 12.821620, 80.044180, "Began Hostel Desk", "Boys Hostels"),
        new CampusZone("N_BLOCK", "N Block Hostel", "N Block Hostel", 12.820744, 80.046548, "N Block Warden Office", "Boys Hostels"),
        new CampusZone("PIERRE_FAUCHARD", "Pierre Fauchard Hostel", "Pierre Fauchard Hostel", 12.821550, 80.047280, "Pierre Fauchard Hostel Desk", "Boys Hostels"),

        // ===== Girls Hostels =====
        new CampusZone("KALPANA_CHAWLA", "Kalpana Chawla Hostel", "Kalpana Chawla Hostel", 12.820405, 80.045355, "Kalpana Chawla Hostel Security", "Girls Hostels"),
        new CampusZone("MEENAKSHI", "Meenakshi Hostel", "Meenakshi Hostel", 12.822319, 80.042359, "Meenakshi Hostel Security", "Girls Hostels"),
        new CampusZone("SENBAGAM", "Senbagam Hostel", "Senbagam Hostel", 12.821950, 80.042380, "Senbagam Hostel Security", "Girls Hostels"),
        new CampusZone("KOPPERUNDEVI", "Kopperundevi Hostel (M Block)", "Kopperundevi (M Block)", 12.820863, 80.045547, "M Block Hostel Security", "Girls Hostels"),
        new CampusZone("MULLAI", "Mullai Hostel (Block D)", "Mullai Hostel (D)", 12.821600, 80.042400, "Mullai Hostel Security", "Girls Hostels"),
        new CampusZone("THAMARAI", "Thamarai Hostel (Block E)", "Thamarai Hostel (E)", 12.821250, 80.042420, "Thamarai Hostel Security", "Girls Hostels"),
        new CampusZone("MALLIGAI", "Malligai Hostel", "Malligai Hostel", 12.820900, 80.042450, "Malligai Hostel Security", "Girls Hostels"),
        new CampusZone("ESQ", "ESQ A & B Blocks", "ESQ A & B Blocks", 12.820651, 80.045996, "ESQ Security Gate", "Girls Hostels"),

        // ===== Medical, Sports, Gates & Transit =====
        new CampusZone("MEDICAL_HOSPITAL", "Medical College Hospital & Research Centre", "Medical Hospital", 12.823571, 80.048096, "Hospital Reception Helpdesk", "Medical & Facilities"),
        new CampusZone("DENTAL_COLLEGE", "Dental College & Hospital", "Dental Block", 12.821040, 80.047958, "Dental Hospital Reception", "Medical & Facilities"),
        new CampusZone("PHARMACY_BLOCK", "College of Pharmacy", "Pharmacy Block", 12.823165, 80.049120, "Pharmacy Block Office", "Medical & Facilities"),
        new CampusZone("SPORTS_COMPLEX", "Central Ground (Beside Vendhar Square / Front of TP2)", "Sports Ground", 12.823871, 80.046286, "Vendhar Square / TP2 Security Post", "Medical & Facilities"),
        new CampusZone("CLOCK_TOWER", "Clock Tower", "Clock Tower", 12.823315, 80.043900, "Central Security Post", "Gates & Transit"),
        new CampusZone("MAIN_GATE_4", "Main Entrance (Gate 4 / Railway Station Gate)", "Main Entrance (Gate 4)", 12.823050, 80.041326, "Main Entrance Gate 4 Cabin", "Gates & Transit"),
        new CampusZone("ARCH_GATE", "Arch Gate (Potheri Entrance)", "Arch Gate", 12.824351, 80.041236, "Arch Gate Security Cabin", "Gates & Transit"),
        new CampusZone("BUS_BAY", "Campus Transport Bus Bay & Parking", "Bus Bay", 12.826091, 80.041558, "Transport Office Counter", "Gates & Transit")
    );

    private CampusZoneCatalog() {}

    public static CampusZone findByIdOrName(String zoneKey) {
        if (zoneKey == null || zoneKey.isBlank()) return null;
        String needle = zoneKey.trim();
        for (CampusZone z : ZONES) {
            if (z.id().equalsIgnoreCase(needle) || z.name().equalsIgnoreCase(needle) || z.shortName().equalsIgnoreCase(needle)) {
                return z;
            }
        }
        return null;
    }

    public static List<Map<String, Object>> toMapList() {
        return ZONES.stream().map(z -> Map.<String, Object>of(
            "id", z.id(),
            "name", z.name(),
            "shortName", z.shortName(),
            "lat", z.lat(),
            "lng", z.lng(),
            "handoverDesk", z.handoverDesk(),
            "category", z.category()
        )).toList();
    }
}
