package com.nagriq;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

// ==================== Main.java ====================

/**
 * Main Server Entry Point & Static Dispatcher for NAGRIQ (Single-Page Portal)
 */
public class Main {
    public static final int DEFAULT_PORT = 8080;

    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        String envPort = System.getenv("PORT");
        if (envPort != null && !envPort.trim().isEmpty()) {
            try { port = Integer.parseInt(envPort.trim()); } catch (NumberFormatException ignored) {}
        }
        if (args.length > 0) {
            try { port = Integer.parseInt(args[0]); } catch (NumberFormatException ignored) {}
        }

        HttpServer server = null;
        int activePort = port;
        for (int p : new int[]{ port, 8088, 8085, 9090 }) {
            try { server = HttpServer.create(new InetSocketAddress(p), 0); activePort = p; break; }
            catch (IOException ignored) {}
        }
        if (server == null) { System.err.println("Could not bind to any test ports."); return; }

        try {
            // 1. Initialize JDBC Database
            DB.init();

            // 2. Initialize Repositories
            ServiceRepository serviceRepo = new ServiceRepository();
            OfficeRepository officeRepo = new OfficeRepository();
            BookingRepository bookingRepo = new BookingRepository(officeRepo);

            // 3. Register REST & Static Endpoints
            server.createContext("/api/services", new ServiceHandler(serviceRepo));
            server.createContext("/api/offices", new OfficeHandler(officeRepo));
            server.createContext("/api/slots/available", new SlotHandler(bookingRepo));
            server.createContext("/api/bookings", new BookingHandler(bookingRepo));
            server.createContext("/api/queue", new QueueHandler(bookingRepo));
            server.createContext("/api/stats", new StatsHandler(serviceRepo, officeRepo, bookingRepo));
            server.createContext("/", new StaticFileHandler(findFrontendDir()));

            server.setExecutor(Executors.newFixedThreadPool(16));
            server.start();

            printBanner(activePort);
        } catch (Exception e) {
            System.err.println("Server startup failed: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static String findFrontendDir() {
        for (String p : new String[]{ "frontend", "../frontend", "." }) {
            File f = new File(p);
            if (f.exists() && f.isDirectory() && new File(f, "index.html").exists()) return f.getAbsolutePath();
        }
        return new File(".").getAbsolutePath();
    }

    private static void printBanner(int port) {
        System.out.println("==================================================================");
        System.out.println("  NAGRIQ (\\u0928\\u093e\\u0917\\u0930\\u093f\\u0915 / \\u0a28\\u0a3e\\u0a17\\u0a30\\u0a3f\\u0a15) - Citizen Services Portal");
        System.out.println("  Government Services of Haryana & Punjab [Java + JDBC]");
        System.out.println("==================================================================");
        System.out.println(">> Web Application URL:   http://localhost:" + port + "/");
        System.out.println("==================================================================");
    }
}

class StaticFileHandler implements HttpHandler {
    private final String baseDir;
    public StaticFileHandler(String baseDir) { this.baseDir = baseDir; }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/") || path.isEmpty()) path = "/index.html";

        File file = new File(baseDir + path);
        if (!file.getCanonicalPath().startsWith(new File(baseDir).getCanonicalPath())) {
            sendResponse(exchange, 403, "Access Denied".getBytes(), "text/plain");
            return;
        }

        if (!file.exists() || file.isDirectory()) {
            file = new File(baseDir + "/index.html");
        }

        sendResponse(exchange, 200, Files.readAllBytes(file.toPath()), getMimeType(file.getName()));
    }

    private void sendResponse(HttpExchange exchange, int status, byte[] bytes, String mime) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", mime);
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
    }

    private String getMimeType(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html; charset=UTF-8";
        if (n.endsWith(".css")) return "text/css; charset=UTF-8";
        if (n.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (n.endsWith(".json")) return "application/json; charset=UTF-8";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }
}


// ==================== DB.java ====================

/**
 * JDBC Database Manager for NAGRIQ Citizen Services Portal
 * Connects to MySQL/MariaDB via JDBC and handles table creation and CRUD operations.
 */
class DB {
    private static Connection conn;
    private static boolean active = false;

    public static synchronized void init() {
        if (active && conn != null) return;
        String url = System.getProperty("db.url", System.getenv().getOrDefault("DB_URL",
            "jdbc:mysql://localhost:3306/nagriq_db?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true"));
        String user = System.getProperty("db.user", System.getenv().getOrDefault("DB_USER", "root"));
        String pass = System.getProperty("db.pass", System.getenv().getOrDefault("DB_PASS", ""));

        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
            conn = DriverManager.getConnection(url, user, pass);
            createTables();
            active = true;
            System.out.println("\u2705 [JDBC] Connected successfully to database: " + url);
        } catch (Exception e) {
            System.out.println("\u2139\ufe0f [JDBC] Database not reachable (" + e.getMessage() + "). Operating in standalone memory mode.");
            active = false;
        }
    }

    public static boolean isActive() { return active; }
    public static Connection getConnection() { return conn; }

    private static void createTables() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS services (" +
                "id VARCHAR(50) PRIMARY KEY, name VARCHAR(200), state VARCHAR(50), category VARCHAR(100), " +
                "department VARCHAR(200), portal_name VARCHAR(200), portal_url VARCHAR(255), statutory_days INT, " +
                "govt_fee INT, kiosk_fee INT, physical_appearance BOOLEAN, description TEXT, " +
                "required_docs TEXT, optional_docs TEXT, eligibility TEXT, steps_to_apply TEXT)");

            st.executeUpdate("CREATE TABLE IF NOT EXISTS offices (" +
                "id VARCHAR(50) PRIMARY KEY, name VARCHAR(200), state VARCHAR(50), district VARCHAR(100), " +
                "office_type VARCHAR(100), address TEXT, pincode VARCHAR(20), phone VARCHAR(50), " +
                "email VARCHAR(100), working_hours VARCHAR(100), active_counters INT, supported_services TEXT)");

            st.executeUpdate("CREATE TABLE IF NOT EXISTS bookings (" +
                "booking_id VARCHAR(50) PRIMARY KEY, token_number VARCHAR(50), citizen_name VARCHAR(100), " +
                "citizen_mobile VARCHAR(20), citizen_email VARCHAR(100), aadhaar_last4 VARCHAR(10), " +
                "state VARCHAR(50), district VARCHAR(100), office_id VARCHAR(50), office_name VARCHAR(200), " +
                "service_id VARCHAR(50), service_name VARCHAR(200), booking_date VARCHAR(20), slot_time VARCHAR(50), " +
                "counter_number INT, status VARCHAR(30), created_at VARCHAR(50), notes TEXT)");
        }
    }

    public static void saveService(GovtService s) {
        if (!active) return;
        String sql = "INSERT INTO services (id, name, state, category, department, portal_name, portal_url, statutory_days, govt_fee, kiosk_fee, physical_appearance, description, required_docs, optional_docs, eligibility, steps_to_apply) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE name=VALUES(name)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, s.getId()); ps.setString(2, s.getName()); ps.setString(3, s.getState());
            ps.setString(4, s.getCategory()); ps.setString(5, s.getDepartment()); ps.setString(6, s.getOfficialPortalName());
            ps.setString(7, s.getOfficialPortalUrl()); ps.setInt(8, s.getStatutoryDays()); ps.setInt(9, s.getGovtFee());
            ps.setInt(10, s.getKioskFee()); ps.setBoolean(11, s.isPhysicalAppearanceRequired()); ps.setString(12, s.getDescription());
            ps.setString(13, String.join(";", s.getRequiredDocuments())); ps.setString(14, String.join(";", s.getOptionalDocuments()));
            ps.setString(15, s.getEligibility()); ps.setString(16, String.join(";", s.getStepsToApply()));
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public static void saveOffice(GovtOffice o) {
        if (!active) return;
        String sql = "INSERT INTO offices (id, name, state, district, office_type, address, pincode, phone, email, working_hours, active_counters, supported_services) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE name=VALUES(name)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, o.getId()); ps.setString(2, o.getName()); ps.setString(3, o.getState());
            ps.setString(4, o.getDistrict()); ps.setString(5, o.getOfficeType()); ps.setString(6, o.getAddress());
            ps.setString(7, o.getPincode()); ps.setString(8, o.getContactPhone()); ps.setString(9, o.getContactEmail());
            ps.setString(10, o.getWorkingHours()); ps.setInt(11, o.getActiveCounters()); ps.setString(12, String.join(";", o.getSupportedServices()));
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public static void saveBooking(Booking b) {
        if (!active) return;
        String sql = "INSERT INTO bookings (booking_id, token_number, citizen_name, citizen_mobile, citizen_email, aadhaar_last4, state, district, office_id, office_name, service_id, service_name, booking_date, slot_time, counter_number, status, created_at, notes) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE status=VALUES(status), counter_number=VALUES(counter_number)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, b.getBookingId()); ps.setString(2, b.getTokenNumber()); ps.setString(3, b.getCitizenName());
            ps.setString(4, b.getCitizenMobile()); ps.setString(5, b.getCitizenEmail()); ps.setString(6, b.getAadhaarLast4());
            ps.setString(7, b.getState()); ps.setString(8, b.getDistrict()); ps.setString(9, b.getOfficeId());
            ps.setString(10, b.getOfficeName()); ps.setString(11, b.getServiceId()); ps.setString(12, b.getServiceName());
            ps.setString(13, b.getBookingDate()); ps.setString(14, b.getSlotTime()); ps.setInt(15, b.getCounterNumber());
            ps.setString(16, b.getStatus()); ps.setString(17, b.getCreatedAt()); ps.setString(18, b.getNotes());
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public static void updateBookingStatus(String idOrToken, String status, int counter) {
        if (!active) return;
        String sql = "UPDATE bookings SET status = ?, counter_number = ? WHERE booking_id = ? OR token_number = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status); ps.setInt(2, counter); ps.setString(3, idOrToken); ps.setString(4, idOrToken);
            ps.executeUpdate();
        } catch (SQLException ignored) {}
    }

    public static int countSlotBookings(String officeId, String date, String time) {
        if (!active) return -1;
        String sql = "SELECT COUNT(*) FROM bookings WHERE office_id = ? AND booking_date = ? AND slot_time = ? AND status != 'CANCELLED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, officeId); ps.setString(2, date); ps.setString(3, time);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getInt(1);
        } catch (SQLException ignored) {}
        return -1;
    }

    public static int getTotalBookingsCount() {
        if (!active) return -1;
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM bookings")) {
            if (rs.next()) return rs.getInt(1);
        } catch (SQLException ignored) {}
        return -1;
    }
}


// ==================== Models.java ====================

/**
 * Domain Models & JSON Serialization Engine for NAGRIQ Citizen Services Portal
 */


class GovtService {
    private String id, name, state, category, department, officialPortalName, officialPortalUrl, description, eligibility;
    private int statutoryDays, govtFee, kioskFee;
    private boolean physicalAppearanceRequired;
    private List<String> requiredDocuments, optionalDocuments, stepsToApply;

    public GovtService() {}
    public GovtService(String id, String name, String state, String category, String department,
                       String officialPortalName, String officialPortalUrl, int statutoryDays,
                       int govtFee, int kioskFee, boolean physicalAppearanceRequired,
                       String description, List<String> requiredDocuments,
                       List<String> optionalDocuments, String eligibility, List<String> stepsToApply) {
        this.id = id; this.name = name; this.state = state; this.category = category; this.department = department;
        this.officialPortalName = officialPortalName; this.officialPortalUrl = officialPortalUrl;
        this.statutoryDays = statutoryDays; this.govtFee = govtFee; this.kioskFee = kioskFee;
        this.physicalAppearanceRequired = physicalAppearanceRequired; this.description = description;
        this.requiredDocuments = requiredDocuments; this.optionalDocuments = optionalDocuments;
        this.eligibility = eligibility; this.stepsToApply = stepsToApply;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getState() { return state; }
    public String getCategory() { return category; }
    public String getDepartment() { return department; }
    public String getOfficialPortalName() { return officialPortalName; }
    public String getOfficialPortalUrl() { return officialPortalUrl; }
    public int getStatutoryDays() { return statutoryDays; }
    public int getGovtFee() { return govtFee; }
    public int getKioskFee() { return kioskFee; }
    public boolean isPhysicalAppearanceRequired() { return physicalAppearanceRequired; }
    public String getDescription() { return description; }
    public List<String> getRequiredDocuments() { return requiredDocuments; }
    public List<String> getOptionalDocuments() { return optionalDocuments; }
    public String getEligibility() { return eligibility; }
    public List<String> getStepsToApply() { return stepsToApply; }
}

class GovtOffice {
    private String id, name, state, district, officeType, address, pincode, contactPhone, contactEmail, workingHours;
    private int activeCounters;
    private List<String> supportedServices;

    public GovtOffice() {}
    public GovtOffice(String id, String name, String state, String district, String officeType,
                      String address, String pincode, String contactPhone, String contactEmail,
                      String workingHours, int activeCounters, List<String> supportedServices) {
        this.id = id; this.name = name; this.state = state; this.district = district; this.officeType = officeType;
        this.address = address; this.pincode = pincode; this.contactPhone = contactPhone;
        this.contactEmail = contactEmail; this.workingHours = workingHours;
        this.activeCounters = activeCounters; this.supportedServices = supportedServices;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getState() { return state; }
    public String getDistrict() { return district; }
    public String getOfficeType() { return officeType; }
    public String getAddress() { return address; }
    public String getPincode() { return pincode; }
    public String getContactPhone() { return contactPhone; }
    public String getContactEmail() { return contactEmail; }
    public String getWorkingHours() { return workingHours; }
    public int getActiveCounters() { return activeCounters; }
    public List<String> getSupportedServices() { return supportedServices; }
}

class Slot {
    private String slotId, timeRange, period, status;
    private int capacity, bookedCount, remainingCapacity;

    public Slot(String slotId, String timeRange, String period, int capacity, int bookedCount) {
        this.slotId = slotId; this.timeRange = timeRange; this.period = period;
        this.capacity = capacity; this.bookedCount = bookedCount;
        this.remainingCapacity = Math.max(0, capacity - bookedCount);
        this.status = this.remainingCapacity == 0 ? "FULL" : (this.remainingCapacity <= 3 ? "LIMITED" : "AVAILABLE");
    }

    public String getSlotId() { return slotId; }
    public String getTimeRange() { return timeRange; }
    public String getPeriod() { return period; }
    public int getCapacity() { return capacity; }
    public int getBookedCount() { return bookedCount; }
    public int getRemainingCapacity() { return remainingCapacity; }
    public String getStatus() { return status; }
}

class Booking {
    private String bookingId, tokenNumber, citizenName, citizenMobile, citizenEmail, aadhaarLast4;
    private String state, district, officeId, officeName, serviceId, serviceName, bookingDate, slotTime, status, createdAt, notes;
    private int counterNumber;

    public Booking(String bookingId, String tokenNumber, String citizenName, String citizenMobile,
                   String citizenEmail, String aadhaarLast4, String state, String district,
                   String officeId, String officeName, String serviceId, String serviceName,
                   String bookingDate, String slotTime, int counterNumber, String status,
                   String createdAt, String notes) {
        this.bookingId = bookingId; this.tokenNumber = tokenNumber; this.citizenName = citizenName;
        this.citizenMobile = citizenMobile; this.citizenEmail = citizenEmail; this.aadhaarLast4 = aadhaarLast4;
        this.state = state; this.district = district; this.officeId = officeId; this.officeName = officeName;
        this.serviceId = serviceId; this.serviceName = serviceName; this.bookingDate = bookingDate;
        this.slotTime = slotTime; this.counterNumber = counterNumber; this.status = status;
        this.createdAt = createdAt; this.notes = notes;
    }

    public String getBookingId() { return bookingId; }
    public String getTokenNumber() { return tokenNumber; }
    public String getCitizenName() { return citizenName; }
    public String getCitizenMobile() { return citizenMobile; }
    public String getCitizenEmail() { return citizenEmail; }
    public String getAadhaarLast4() { return aadhaarLast4; }
    public String getState() { return state; }
    public String getDistrict() { return district; }
    public String getOfficeId() { return officeId; }
    public String getOfficeName() { return officeName; }
    public String getServiceId() { return serviceId; }
    public String getServiceName() { return serviceName; }
    public String getBookingDate() { return bookingDate; }
    public String getSlotTime() { return slotTime; }
    public int getCounterNumber() { return counterNumber; }
    public void setCounterNumber(int counterNumber) { this.counterNumber = counterNumber; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCreatedAt() { return createdAt; }
    public String getNotes() { return notes; }
}

class QueueStatus {
    private String officeId, officeName, date, currentServingToken;
    private int currentCounter, waitingCount, completedCount, totalBookedToday, avgWaitMinutes;
    private List<Booking> recentTokens;

    public QueueStatus(String officeId, String officeName, String date, String currentServingToken,
                       int currentCounter, int waitingCount, int completedCount,
                       int totalBookedToday, int avgWaitMinutes, List<Booking> recentTokens) {
        this.officeId = officeId; this.officeName = officeName; this.date = date;
        this.currentServingToken = currentServingToken; this.currentCounter = currentCounter;
        this.waitingCount = waitingCount; this.completedCount = completedCount;
        this.totalBookedToday = totalBookedToday; this.avgWaitMinutes = avgWaitMinutes;
        this.recentTokens = recentTokens;
    }

    public String getOfficeId() { return officeId; }
    public String getOfficeName() { return officeName; }
    public String getDate() { return date; }
    public String getCurrentServingToken() { return currentServingToken; }
    public int getCurrentCounter() { return currentCounter; }
    public int getWaitingCount() { return waitingCount; }
    public int getCompletedCount() { return completedCount; }
    public int getTotalBookedToday() { return totalBookedToday; }
    public int getAvgWaitMinutes() { return avgWaitMinutes; }
    public List<Booking> getRecentTokens() { return recentTokens; }
}

class JsonUtil {
    public static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    public static String toJson(String k, String v) { return "\"" + escape(k) + "\":\"" + escape(v) + "\""; }
    public static String toJson(String k, int v) { return "\"" + escape(k) + "\":" + v; }
    public static String toJson(String k, boolean v) { return "\"" + escape(k) + "\":" + v; }

    public static String stringListToJson(List<String> list) {
        if (list == null) return "[]";
        return "[" + list.stream().map(s -> "\"" + escape(s) + "\"").collect(Collectors.joining(",")) + "]";
    }

    public static <T> String listToJson(List<T> list, java.util.function.Function<T, String> mapper) {
        return list == null ? "[]" : "[" + list.stream().map(mapper).collect(Collectors.joining(",")) + "]";
    }

    public static String serviceListToJson(List<GovtService> list) { return listToJson(list, JsonUtil::serviceToJson); }
    public static String officeListToJson(List<GovtOffice> list) { return listToJson(list, JsonUtil::officeToJson); }
    public static String slotListToJson(List<Slot> list) { return listToJson(list, JsonUtil::slotToJson); }
    public static String bookingListToJson(List<Booking> list) { return listToJson(list, JsonUtil::bookingToJson); }

    public static String serviceToJson(GovtService s) {
        if (s == null) return "null";
        return "{" + toJson("id", s.getId()) + "," + toJson("name", s.getName()) + "," + toJson("state", s.getState()) + "," +
            toJson("category", s.getCategory()) + "," + toJson("department", s.getDepartment()) + "," +
            toJson("officialPortalName", s.getOfficialPortalName()) + "," + toJson("officialPortalUrl", s.getOfficialPortalUrl()) + "," +
            toJson("statutoryDays", s.getStatutoryDays()) + "," + toJson("govtFee", s.getGovtFee()) + "," +
            toJson("kioskFee", s.getKioskFee()) + "," + toJson("physicalAppearanceRequired", s.isPhysicalAppearanceRequired()) + "," +
            toJson("description", s.getDescription()) + ",\"requiredDocuments\":" + stringListToJson(s.getRequiredDocuments()) + "," +
            "\"optionalDocuments\":" + stringListToJson(s.getOptionalDocuments()) + "," + toJson("eligibility", s.getEligibility()) + "," +
            "\"stepsToApply\":" + stringListToJson(s.getStepsToApply()) + "}";
    }

    public static String officeToJson(GovtOffice o) {
        if (o == null) return "null";
        return "{" + toJson("id", o.getId()) + "," + toJson("name", o.getName()) + "," + toJson("state", o.getState()) + "," +
            toJson("district", o.getDistrict()) + "," + toJson("officeType", o.getOfficeType()) + "," +
            toJson("address", o.getAddress()) + "," + toJson("pincode", o.getPincode()) + "," +
            toJson("contactPhone", o.getContactPhone()) + "," + toJson("contactEmail", o.getContactEmail()) + "," +
            toJson("workingHours", o.getWorkingHours()) + "," + toJson("activeCounters", o.getActiveCounters()) + "," +
            "\"supportedServices\":" + stringListToJson(o.getSupportedServices()) + "}";
    }

    public static String slotToJson(Slot s) {
        if (s == null) return "null";
        return "{" + toJson("slotId", s.getSlotId()) + "," + toJson("timeRange", s.getTimeRange()) + "," +
            toJson("period", s.getPeriod()) + "," + toJson("capacity", s.getCapacity()) + "," +
            toJson("bookedCount", s.getBookedCount()) + "," + toJson("remainingCapacity", s.getRemainingCapacity()) + "," +
            toJson("status", s.getStatus()) + "}";
    }

    public static String bookingToJson(Booking b) {
        if (b == null) return "null";
        return "{" + toJson("bookingId", b.getBookingId()) + "," + toJson("tokenNumber", b.getTokenNumber()) + "," +
            toJson("citizenName", b.getCitizenName()) + "," + toJson("citizenMobile", b.getCitizenMobile()) + "," +
            toJson("citizenEmail", b.getCitizenEmail()) + "," + toJson("aadhaarLast4", b.getAadhaarLast4()) + "," +
            toJson("state", b.getState()) + "," + toJson("district", b.getDistrict()) + "," +
            toJson("officeId", b.getOfficeId()) + "," + toJson("officeName", b.getOfficeName()) + "," +
            toJson("serviceId", b.getServiceId()) + "," + toJson("serviceName", b.getServiceName()) + "," +
            toJson("bookingDate", b.getBookingDate()) + "," + toJson("slotTime", b.getSlotTime()) + "," +
            toJson("counterNumber", b.getCounterNumber()) + "," + toJson("status", b.getStatus()) + "," +
            toJson("createdAt", b.getCreatedAt()) + "," + toJson("notes", b.getNotes() == null ? "" : b.getNotes()) + "}";
    }

    public static String queueStatusToJson(QueueStatus q) {
        if (q == null) return "null";
        return "{" + toJson("officeId", q.getOfficeId()) + "," + toJson("officeName", q.getOfficeName()) + "," +
            toJson("date", q.getDate()) + "," + toJson("currentServingToken", q.getCurrentServingToken() == null ? "None" : q.getCurrentServingToken()) + "," +
            toJson("currentCounter", q.getCurrentCounter()) + "," + toJson("waitingCount", q.getWaitingCount()) + "," +
            toJson("completedCount", q.getCompletedCount()) + "," + toJson("totalBookedToday", q.getTotalBookedToday()) + "," +
            toJson("avgWaitMinutes", q.getAvgWaitMinutes()) + ",\"recentTokens\":" + bookingListToJson(q.getRecentTokens()) + "}";
    }

    public static Map<String, String> parseSimpleJson(String json) {
        Map<String, String> map = new HashMap<>();
        if (json == null) return map;
        json = json.trim().replaceAll("^\\{|\\}$", "");
        boolean inQuotes = false;
        StringBuilder k = new StringBuilder(), v = new StringBuilder();
        boolean readingKey = true;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) { (readingKey ? k : v).append(json.charAt(++i)); continue; }
            if (c == '"') { inQuotes = !inQuotes; continue; }
            if (!inQuotes && c == ':') { readingKey = false; continue; }
            if (!inQuotes && c == ',') {
                if (k.length() > 0) map.put(k.toString().trim(), unquote(v.toString()));
                k.setLength(0); v.setLength(0); readingKey = true; continue;
            }
            (readingKey ? k : v).append(c);
        }
        if (k.length() > 0) map.put(k.toString().trim(), unquote(v.toString()));
        return map;
    }

    private static String unquote(String s) {
        s = s.trim();
        return (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) ? s.substring(1, s.length() - 1) : s;
    }
}


// ==================== Repositories.java ====================

/**
 * Business Repositories with In-Memory State & JDBC Persistence
 */


class ServiceRepository {
    private final Map<String, GovtService> services = new LinkedHashMap<>();

    public ServiceRepository() { seedServices(); }

    private void seedServices() {
        addService(new GovtService( "hr-caste-cert", "Scheduled Caste (SC) / Backward Class (BC) Certificate", "Haryana", "Certificates", "Revenue & Disaster Management Department", "Antyodaya SARAL Haryana Portal", "https:", 7, 30, 10, false, "Official certificate certifying membership in SC, BC-A, BC-B or OBC categories in Haryana for admissions, scholarships, and jobs.", Arrays.asList( "Parivar Pehchan Patra (PPP / Family ID) with verified caste data", "Aadhaar Card of Applicant", "Father's Caste Certificate OR Ancestral Land Record proving caste", "Self Declaration Form (Signed by Applicant / Parent)", "Passport size color photograph (recent)" ), Arrays.asList( "School leaving certificate / 10th marksheet mentioning father's name", "Patwari report (only required if PPP caste verification is pending)" ), "Citizen must be a permanent resident of Haryana belonging to notified SC/BC lists.", Arrays.asList( "Login with Citizen ID on Antyodaya SARAL portal (saralharyana.gov.in)", "Search service 'Issuance of SC/BC Certificate' and enter PPP Family ID", "System auto-fetches family details; confirm member name and upload required documents", "Pay government fee of Rs. 30 + kiosk fee of Rs. 10 online or book counter appointment on NAGRIQ", "Application moves to Tehsildar; digitally signed certificate is issued within 7 days" ) ));
        addService(new GovtService( "hr-domicile-cert", "Resident / Domicile Certificate (Haryana Domicile)", "Haryana", "Certificates", "Revenue Department / District Administration", "Antyodaya SARAL Haryana Portal", "https:", 7, 30, 10, false, "Proof of permanent residence in Haryana required for Haryana State Quota seats in colleges, CET exams, government recruitment, and state welfare subsidies.", Arrays.asList( "Parivar Pehchan Patra (PPP) Family ID", "Aadhaar Card of Applicant and Parent (if minor)", "15 Years Continuous Stay Proof (Electricity bills / Water bills / Registered Sale deed / Voter card)", "School Certificates from Class 1 to 10th or 12th studied in Haryana", "Self Declaration of non-claim of domicile of any other State" ), Arrays.asList( "Verification by Municipal Councillor (Urban) or Village Sarpanch (Rural)", "Employer Certificate (for State/Central Govt employees posted in Haryana for 3+ years)" ), "Citizen or their parents residing in Haryana continuously for at least 15 years.", Arrays.asList( "Open SARAL Haryana portal or visit local Antyodaya Saral Kendra", "Enter PPP Family ID and verify OTP received on registered mobile", "Upload 15-year residence proof documents in PDF format", "Submit and pay Rs. 30 fee; Tehsildar approves application electronically within 7 working days" ) ));
        addService(new GovtService( "hr-income-cert", "Income & Asset Certificate (EWS & General)", "Haryana", "Certificates", "Revenue & Social Justice Department", "Antyodaya SARAL Haryana Portal", "https:", 7, 30, 10, false, "Certified annual family income statement required for availing EWS 10% reservation, fee concessions, higher education scholarships, and Ayushman Bharat health card benefits.", Arrays.asList( "Parivar Pehchan Patra (PPP) with verified annual income by Local Committee", "Aadhaar Card of all family members", "Salary Slip / Form 16 / ITR acknowledgement (for salaried / business persons)", "Self-declaration affidavit of total annual agricultural & non-agricultural income" ), Arrays.asList("Bank statement for last 6 months", "Copy of BPL Ration Card (if applicable)"), "Permanent residents of Haryana with family income verified in PPP database.", Arrays.asList( "Visit Antyodaya SARAL portal or use NAGRIQ slot booking for document verification", "Select 'Income Certificate' under Revenue Department", "Fetch verified income bracket from PPP registry", "Submit application and receive barcoded certificate online in 7 days" ) ));
        addService(new GovtService( "hr-dl-service", "Permanent Driving License (New / Renewal) & Driving Test", "Haryana", "Transport", "Regional Transport Authority (RTA) / Transport Dept Haryana", "Parivahan Sewa Portal (Sarathi)", "https:", 7, 700, 50, true, "Issuance of permanent motor vehicle driving license after passing mandatory practical skill test at Automated Driving Test Track (ADTT) in Haryana.", Arrays.asList( "Valid Learner's License (minimum 30 days old and within 180 days validity)", "Form 1 (Physical Fitness Self-Declaration)", "Form 1A (Medical Certificate by registered MBBS doctor for applicants over 40 yrs / commercial)", "Proof of Age (Birth Certificate / 10th Marksheet / Passport)", "Proof of Address in Haryana (Aadhaar / Voter ID / Rent Agreement / Electricity Bill)", "Form 5 Driving School Certificate (mandatory for Transport / Commercial vehicles)" ), Arrays.asList("Existing original DL", "FIR / Lost NCR report (if applying for duplicate DL)"), "Must hold a valid Learner's License for at least 30 days; minimum age 18 for LMV, 20 for Transport.", Arrays.asList( "Apply on Parivahan Sewa Portal under Haryana State", "Fill Form 2, upload LL copy, address & age proof, and pay statutory fee (Rs. 700)", "Book physical appearance & test track slot on NAGRIQ or Parivahan", "Visit RTA Track on designated date with own vehicle, original documents, and token slip", "Pass computerized driving track test (sensor-based); DL dispatched via Speed Post in 7 days" ) ));
        addService(new GovtService( "hr-land-registry", "Land / Property Deed Registration & Nakal Jamabandi", "Haryana", "Revenue & Land", "Revenue & Disaster Management Dept Haryana", "Jamabandi Haryana Portal", "https:", 1, 500, 100, true, "Online appointment booking for physical execution and biometric registration of Sale Deeds, Gift Deeds, Lease, Transfer Deeds, and instant certified Jamabandi copies.", Arrays.asList( "Drafted Deed Agreement on appropriate Haryana E-Stamp paper", "Parivar Pehchan Patra (PPP) of Buyer and Seller", "Aadhaar Card & PAN Card of Buyer, Seller, and 2 Local Witnesses", "Property ID & No Dues Certificate (NDC) from Urban Local Bodies (for urban properties)", "Original Title / Ownership documents & Latest Nakal Jamabandi from Patwari", "HSVP / Town Planning NOC (if property is within controlled urban boundary)" ), Arrays.asList("TDS 1% Challan Form 26QB", "POA (Power of Attorney) registered copy"), "Property owners / purchasers holding valid title, clear property tax dues, and verified stamp duty.", Arrays.asList( "Generate Property Tax No Dues Certificate (NDC) and purchase E-Stamp on Jamabandi portal", "Fill Registry Appointment Form and upload deed draft", "Book date and time slot for Tehsil office appearance on NAGRIQ", "Buyer, Seller and 2 Witnesses appear before Sub-Registrar on chosen date for biometrics & photo", "Sub-Registrar signs registry; registered deed document delivered same day" ) ));
        addService(new GovtService( "hr-ration-card", "New Smart Ration Card / Member Addition", "Haryana", "Social Welfare", "Food, Civil Supplies & Consumer Affairs Haryana", "ePDS Haryana / Mera Parivar", "https:", 15, 0, 20, false, "Automatic issuance of Pink (AAY), Yellow (BPL), or Khaki (General) Smart Ration Cards based on verified family income in Parivar Pehchan Patra, plus ration dealer allocation.", Arrays.asList( "Verified Parivar Pehchan Patra (PPP) Family ID", "Aadhaar Card of Head of Family and all members", "Birth Certificate of child (for member addition)", "Marriage Certificate & Surrender slip from parental ration card (for adding bride)" ), Arrays.asList("Electricity consumer number proof", "Income affidavit"), "Families residing in Haryana with active PPP ID. Auto-upgraded to BPL if verified income < Rs. 1.80 Lakh.", Arrays.asList( "Update family details and income status on Mera Parivar portal", "Eligible BPL/AAY ration cards are auto-generated monthly based on verified income", "Download e-Ration card online or collect physical NFC card from local Fair Price Shop (FPS)" ) ));
        addService(new GovtService( "hr-police-verification", "Police Clearance Certificate (PCC) & Character Verification", "Haryana", "Police & Verification", "Haryana Police (Citizen Services)", "HarSamay Citizen Portal", "https:", 15, 50, 20, false, "Official verification report certifying clear criminal record for private employment, abroad visa, cab driver licensing, arms license, and government job character antecedents.", Arrays.asList( "Aadhaar Card of Applicant", "Passport copy (mandatory for visa/emigration clearance)", "Two Local Respected Witnesses with their Aadhaar cards and mobile numbers", "Proof of Current Residence in Haryana (Electricity bill / Rent agreement)", "Letter of requisition from employer or embassy (if applicable)" ), Arrays.asList("10th Marksheet or PAN Card", "Affidavit stating no pending criminal trial"), "Any resident of Haryana with no active criminal convictions or pending cognizable FIRs.", Arrays.asList( "Register on HarSamay Portal (harsamay.gov.in) with mobile number", "Select 'Character Verification Request' and enter residential address & police station jurisdiction", "Upload identity proof and pay Rs. 50 online fee", "Local Beat Constable visits residence or citizen visits Police Station for physical verification", "SP Office approves and digitally signed PCC is issued online within 15 days" ) ));
        addService(new GovtService( "hr-marriage-reg", "Marriage Registration Certificate", "Haryana", "Certificates", "Joint Sub-Registrar / Urban Local Bodies", "Shaadi Haryana Portal (e-Disha)", "https:", 7, 100, 50, true, "Legal registration of marriage under Hindu Marriage Act 1955 or Special Marriage Act 1954 with issuance of official bilingual computerised certificate.", Arrays.asList( "Joint Application signed by Bridegroom and Bride", "Age Proof of Bridegroom (21+ yrs) and Bride (18+ yrs): 10th Certificate / Birth Cert / Passport", "Residence Proof of either party in Haryana: Aadhaar / Voter ID / PPP", "Marriage Proof: Wedding Invitation Card, Marriage photo showing rituals, or Mandir/Gurudwara certificate", "Separate Affidavits by Husband and Wife regarding date, place, marital status, and nationality", "Aadhaar & photos of 2 adult witnesses who attended the marriage ceremony" ), Arrays.asList("Divorce decree (if previously married)", "Death certificate of spouse (if widow)"), "Bride minimum 18 yrs, Groom minimum 21 yrs; marriage solemnized in Haryana or either party resident.", Arrays.asList( "Apply online on shaadi.edisha.gov.in and upload wedding photos and witness documents", "Select Tehsil / Municipal office jurisdiction and pay Rs. 100 registration fee", "Book physical appearance date slot on NAGRIQ", "Both spouses and 2 witnesses appear before Registrar with original documents and photos", "Registrar verifies identities and signs registration register; certificate issued same day" ) ));
        addService(new GovtService( "pb-caste-cert", "Scheduled Caste (SC) / Backward Class (BC) Certificate", "Punjab", "Certificates", "Department of Welfare of SCs & BCs / Sewa Kendras", "e-Sewa Punjab Portal", "https:", 14, 60, 0, true, "Official certificate certifying membership in SC, BC or OBC categories in Punjab under Punjab Right to Service Act 2011 for affirmative action, quotas, and scholarships.", Arrays.asList( "Aadhaar Card of Applicant", "Father's Caste Certificate OR Halqa Patwari / Lambardar verification report", "Self Declaration by Parent / Guardian", "Residence Proof in Punjab (Voter Card / Electricity Bill / Ration Card)", "Passport size color photograph (live photo is also captured at Sewa Kendra)" ), Arrays.asList("School Leaving Certificate", "Income proof (mandatory for BC certificate)"), "Citizen must be a permanent resident of Punjab belonging to castes listed in Punjab Government Gazette.", Arrays.asList( "Visit local Punjab Sewa Kendra or book queue slot on NAGRIQ to avoid waiting", "Submit verification report signed by Lambardar/Sarpanch or Councillor", "Counter operator captures live biometric & web camera photograph", "Pay facilitation fee of Rs. 60; Tehsildar approves digitally within 14 working days", "Collect barcoded certificate from Sewa Kendra or download via Connect Punjab portal" ) ));
        addService(new GovtService( "pb-domicile-cert", "Punjab Residence / Domicile Certificate", "Punjab", "Certificates", "Department of Revenue / Punjab Sewa Kendras", "Connect Punjab Portal / e-Sewa", "https:", 14, 60, 0, false, "Permanent Resident Certificate of Punjab certifying 5 years continuous domicile required for medical/engineering admissions, Punjab Civil Services (PPSC), and state recruitments.", Arrays.asList( "Aadhaar Card of Applicant & Parent", "5 Years Continuous Stay Proof in Punjab (Registered title deed, 5 years electricity bills, or voter list)", "School educational certificates for continuous 5 years study in Punjab", "Report of Halqa Patwari (Rural) or Municipal Councillor (Urban)", "Self-declaration undertaking of not having residence certificate of another State" ), Arrays.asList("Punjab Government Employee Certificate", "Copy of Punjab Ration Card"), "Persons residing in Punjab continuously for at least 5 years or children of Punjab Govt employees.", Arrays.asList( "Fill online form on Connect Punjab (connect.punjab.gov.in) or book appointment on NAGRIQ", "Upload 5-year stay records and councillor verification report", "Pay Rs. 60 Sewa Kendra fee; Sub-Divisional Magistrate / Tehsildar approves application", "Barcoded computerised certificate available for download within 14 working days" ) ));
        addService(new GovtService( "pb-income-cert", "Income & Asset Certificate (EWS & General)", "Punjab", "Certificates", "Department of Social Security / Revenue", "e-Sewa Punjab Portal", "https:", 14, 60, 0, false, "Comprehensive family income certificate issued by Tehsildar for fee waivers, Dr. Ambedkar post-matric scholarship, Ashirwad scheme, and 10% EWS reservation in Punjab.", Arrays.asList( "Aadhaar Card of all family members", "Patwari report certifying agricultural land holding and annual crop income", "Salary certificate / Form 16 / ITR copy (for non-agricultural income)", "Copy of Ration Card / Parivar register showing family composition", "Self-declaration affidavit detailing all income sources" ), Arrays.asList("Copy of Smart Ration Card (Blue card)", "Bank passbook statement"), "Permanent residents of Punjab applying for educational concessions, scholarships, or reservation.", Arrays.asList( "Obtain signature of Halqa Patwari on standard revenue verification form", "Book slot on NAGRIQ for District Sewa Kendra submission", "Operator scans documents and generates tracking acknowledgement receipt", "Tehsildar issues certificate within 14 days under Right to Service Act" ) ));
        addService(new GovtService( "pb-dl-service", "Automated Driving Test & Permanent DL (Punjab)", "Punjab", "Transport", "Punjab State Transport Commissioner / DTO", "Punjab Transport Portal / Parivahan", "https:", 10, 750, 50, true, "Computerized sensor-based driving skill evaluation at Punjab Automated Driving Test Tracks (ADTT) and issuance of PVC Smart Card Driving License.", Arrays.asList( "Valid Punjab Learner's License (minimum 30 days old)", "Online Application Form (Form 2) from Parivahan Sarathi", "Medical Certificate Form 1A signed by Government Medical Officer", "Aadhaar Card as Address & Age Proof in Punjab", "Slot Booking Confirmation Slip for ADTT center" ), Arrays.asList("Old DL", "Blood group test report from certified lab"), "Holder of active Learner's License for 30+ days. Must provide own test vehicle with valid insurance.", Arrays.asList( "Pay Rs. 750 test & license fee on Parivahan Sarathi choosing Punjab DTO", "Select test date and book queue token slot on NAGRIQ", "Arrive at ADTT center 15 mins prior", "Undergo biometric check and drive on 360-degree sensor automated track", "System generates instant pass/fail report; smart card DL dispatched by Speed Post in 10 days" ) ));
        addService(new GovtService( "pb-fard-jamabandi", "PLRS Land Fard / Jamabandi & Sale Deed Registration", "Punjab", "Revenue & Land", "Punjab Land Records Society (PLRS) / Revenue Dept", "PLRS Portal (plrs.org.in)", "https:", 1, 20, 50, true, "Instant certified Fard issuance from PLRS computerised Fard Kendras and physical slot booking for Sub-Registrar Tehsil deed execution with e-Stamp and biometric verification.", Arrays.asList( "Drafted Deed Agreement on Punjab E-Stamp Paper (purchased from StockHolding / e-Stamping)", "Aadhaar Card and PAN Card of Seller, Purchaser, and 2 Local Witnesses", "Fard Jamabandi Nakal issued within last 3 months by Fard Kendra", "NOC from Municipal Corporation / GMADA / GLADA / PDA (for urban plots/colonies)", "Previous registered title deed chain / allotment letter" ), Arrays.asList("TDS challan receipt", "Mutation sanction copy (Intkal)"), "Land and property owners in Punjab executing title transfers, sales, gifts, mortgages, or leases.", Arrays.asList( "Obtain instant computerised Fard by entering Khewat/Khatoni on plrs.org.in", "Calculate stamp duty (7% for male, 5% for female buyers) and purchase Punjab E-Stamp", "Book physical appearance date slot at Sub-Registrar office on NAGRIQ", "Parties appear before Sub-Registrar with witnesses; live photo & thumb impression recorded", "Registered deed document handed over within 2 hours of execution" ) ));
        addService(new GovtService( "pb-saanjh-pcc", "Punjab Police SAANJH Character Verification & PCC", "Punjab", "Police & Verification", "Community Affairs Division (Punjab Police)", "SAANJH Citizen Portal", "https:", 21, 100, 0, true, "Community policing verification certificate issued by SAANJH Kendras across Punjab for job onboarding, passport/visa requirements, arms license, and tenant/servant record.", Arrays.asList( "Aadhaar Card of Applicant", "Passport copy (mandatory for immigration and visa clearances)", "Two Local Character Reference Letters from respectable local residents with contact details", "Proof of Address in Punjab (Voter ID / Electricity bill / Property deed)", "Two passport sized recent photographs" ), Arrays.asList("Offer letter or verification requisition", "Self-declaration affidavit"), "Any resident of Punjab having jurisdiction under local SAANJH Kendra.", Arrays.asList( "Submit request on saanjh.punjabpolice.gov.in or book slot on NAGRIQ for SAANJH Kendra", "Operator issues SAANJH token; pay Rs. 100 facilitation fee", "Police station conducts field antecedents check and verifies court record", "Deputy Superintendent of Police (DSP) signs PCC digitally; delivered within 21 days" ) ));
        addService(new GovtService( "pb-senior-citizen", "Senior Citizen Identity Card", "Punjab", "Social Welfare", "Department of Social Security and Women & Child Development", "e-Sewa Punjab Portal", "https:", 10, 40, 0, false, "Official state-recognized senior citizen photo identity card providing priority queues at public offices, concessional bus travel on PRTC/PUNBUS, and legal protections under Senior Citizens Act.", Arrays.asList( "Proof of Age (60 Years & Above): Birth Certificate / 10th Certificate / Voter ID / Passport", "Aadhaar Card of Applicant", "Certified Blood Group Report from authorized lab", "Residence proof in Punjab", "3 Recent passport size photographs" ), Arrays.asList("Medical health fitness summary", "Emergency family contact details"), "Residents of Punjab who have completed 60 years of age.", Arrays.asList( "Apply online via e-Sewa Punjab or book slot on NAGRIQ for quick Sewa Kendra processing", "Submit age proof and blood group documentation", "Pay Rs. 40 card processing fee; District Social Security Officer (DSSO) approves application", "Senior Citizen ID Card issued within 10 working days" ) ));
        addService(new GovtService( "pb-rural-cert", "Rural Area Certificate", "Punjab", "Certificates", "Revenue & Rural Development Dept", "e-Sewa Punjab Portal", "https:", 15, 60, 0, false, "Statutory certificate proving schooling and continuous residence in designated rural village areas of Punjab, required for rural reservation seats in Baba Farid Health Sciences (BFUHS) and PAU.", Arrays.asList( "Verification report from Halqa Patwari & Block Development and Panchayat Officer (BDPO)", "School Principal Certificate proving student studied continuously for 5 years in rural school", "Aadhaar Card of Candidate and Father", "Proof of agricultural land / ancestral residence in Punjab village", "Self Declaration by Parent" ), Arrays.asList("Gram Panchayat resolution copy", "Matriculation marksheet"), "Students who have completed minimum 5 years of schooling in a designated rural educational institution in Punjab.", Arrays.asList( "Download rural certificate format and obtain signature from School Principal and BDPO", "Book queue slot at Sub-Divisional Sewa Kendra on NAGRIQ", "Submit completed dossier; Sub-Divisional Magistrate (SDM) reviews and signs digitally", "Collect approved certificate within 15 working days" ) ));
    }

    public void addService(GovtService s) {
        services.put(s.getId(), s);
        DB.saveService(s);
    }

    public Optional<GovtService> getById(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(services.get(id));
    }

    public List<GovtService> getAllServices() { return new ArrayList<>(services.values()); }

    public List<GovtService> searchAndFilter(String state, String category, String query) {
        return services.values().stream().filter(s -> {
            if (state != null && !state.isEmpty() && !state.equalsIgnoreCase("All") && !s.getState().equalsIgnoreCase("Both") && !s.getState().equalsIgnoreCase(state)) return false;
            if (category != null && !category.isEmpty() && !category.equalsIgnoreCase("All") && !s.getCategory().equalsIgnoreCase(category)) return false;
            if (query != null && !query.trim().isEmpty()) {
                String q = query.trim().toLowerCase();
                boolean matchName = s.getName().toLowerCase().contains(q);
                boolean matchDept = s.getDepartment().toLowerCase().contains(q);
                boolean matchDesc = s.getDescription().toLowerCase().contains(q);
                boolean matchDocs = s.getRequiredDocuments().stream().anyMatch(d -> d.toLowerCase().contains(q));
                return matchName || matchDept || matchDesc || matchDocs;
            }
            return true;
        }).collect(Collectors.toList());
    }
}

class OfficeRepository {
    private final Map<String, GovtOffice> offices = new LinkedHashMap<>();

    public OfficeRepository() { seedOffices(); }

    private void seedOffices() {
        addOffice(new GovtOffice( "hr-ggm-saral", "Antyodaya SARAL Kendra & Citizen Facilitation Centre - Gurugram", "Haryana", "Gurugram", "Antyodaya SARAL Kendra", "Mini Secretariat Complex, Opposite Rajiv Chowk, Sector 1, Gurugram", "122001", "0124-2321144 / 1800-180-2022", "saral.gurugram@hry.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM (Closed 2nd Sat & Holidays)", 8, Arrays.asList("hr-caste-cert", "hr-domicile-cert", "hr-income-cert", "hr-ration-card", "hr-police-verification") ));
        addOffice(new GovtOffice( "hr-ggm-rta", "Regional Transport Authority (RTA) & Driving Test Track - Gurugram", "Haryana", "Gurugram", "RTA / DTO Office", "Automated Driving Test Track, Near HUDA City Centre, Sector 29, Gurugram", "122009", "0124-2224500", "rta.gurugram@hry.gov.in", "Monday - Friday: 09:00 AM - 04:30 PM", 6, Arrays.asList("hr-dl-service") ));
        addOffice(new GovtOffice( "hr-ggm-tehsil", "Tehsil & Sub-Registrar Office - Gurugram", "Haryana", "Gurugram", "Tehsil / Sub-Registrar", "Sub-Registrar Complex, Civil Lines, Near Judicial Court, Gurugram", "122001", "0124-2322355", "tehsildar.ggm@hry.gov.in", "Monday - Friday: 09:30 AM - 05:00 PM", 5, Arrays.asList("hr-land-registry", "hr-marriage-reg", "hr-domicile-cert") ));
        addOffice(new GovtOffice( "hr-fbd-saral", "Antyodaya SARAL Kendra - Faridabad", "Haryana", "Faridabad", "Antyodaya SARAL Kendra", "DC Office Complex, Mini Secretariat, Sector 12, Faridabad", "121007", "0129-2227936", "saral.faridabad@hry.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 7, Arrays.asList("hr-caste-cert", "hr-domicile-cert", "hr-income-cert", "hr-ration-card") ));
        addOffice(new GovtOffice( "hr-karnal-saral", "District Citizen Facilitation Centre & Tehsil - Karnal", "Haryana", "Karnal", "Antyodaya SARAL Kendra", "Mini Secretariat, Mall Road, Civil Lines, Karnal", "132001", "0184-2267700", "saral.karnal@hry.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 6, Arrays.asList("hr-caste-cert", "hr-domicile-cert", "hr-income-cert", "hr-land-registry", "hr-marriage-reg") ));
        addOffice(new GovtOffice( "hr-pck-rta", "Regional Transport Authority & SARAL Center - Panchkula", "Haryana", "Panchkula", "RTA / DTO Office", "Sector 1, Old Panchkula Complex, Panchkula", "134112", "0172-2566100", "rta.pchk@hry.gov.in", "Monday - Friday: 09:00 AM - 05:00 PM", 6, Arrays.asList("hr-dl-service", "hr-caste-cert", "hr-domicile-cert", "hr-income-cert") ));
        addOffice(new GovtOffice( "hr-amb-saral", "Antyodaya SARAL Kendra - Ambala", "Haryana", "Ambala", "Antyodaya SARAL Kendra", "DC Office Complex, Ambala City", "134003", "0171-2530489", "saral.ambala@hry.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 5, Arrays.asList("hr-caste-cert", "hr-domicile-cert", "hr-income-cert", "hr-marriage-reg") ));
        addOffice(new GovtOffice( "pb-moh-sewa", "District Sewa Kendra (Type-A) - SAS Nagar (Mohali)", "Punjab", "SAS Nagar (Mohali)", "Sewa Kendra", "District Administrative Complex (DAC), Sector 76, SAS Nagar, Mohali", "160071", "0172-2219500 / 1100 (Toll Free)", "sewakendra.mohali@punjab.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM (Lunch 1:30 - 2:00 PM)", 10, Arrays.asList("pb-caste-cert", "pb-domicile-cert", "pb-income-cert", "pb-senior-citizen", "pb-rural-cert") ));
        addOffice(new GovtOffice( "pb-moh-adtt", "Automated Driving Test Track & RTA - Mohali", "Punjab", "SAS Nagar (Mohali)", "RTA / DTO Office", "Near Police Lines, Sector 82, Industrial Area, SAS Nagar, Mohali", "160055", "0172-2219515", "dto.mohali@punjab.gov.in", "Monday - Friday: 09:00 AM - 04:30 PM", 6, Arrays.asList("pb-dl-service") ));
        addOffice(new GovtOffice( "pb-moh-saanjh", "Punjab Police SAANJH Kendra - Mohali Sub-Division", "Punjab", "SAS Nagar (Mohali)", "Police SAANJH", "Police Station Complex, Phase 7, SAS Nagar, Mohali", "160062", "0172-2225477", "saanjh.mohali@punjabpolice.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 4, Arrays.asList("pb-saanjh-pcc") ));
        addOffice(new GovtOffice( "pb-ldh-sewa", "Central District Sewa Kendra - Ludhiana", "Punjab", "Ludhiana", "Sewa Kendra", "Mini Secretariat Complex, Near Bharat Nagar Chowk, Ferozepur Road, Ludhiana", "141001", "0161-2403100", "sewakendra.ldh@punjab.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 12, Arrays.asList("pb-caste-cert", "pb-domicile-cert", "pb-income-cert", "pb-senior-citizen", "pb-rural-cert") ));
        addOffice(new GovtOffice( "pb-ldh-adtt", "Automated Driving Test Track (ADTT) - Ludhiana", "Punjab", "Ludhiana", "RTA / DTO Office", "Children Traffic Training Park, Model Town Extension, Ludhiana", "141002", "0161-2412850", "rta.ludhiana@punjab.gov.in", "Monday - Friday: 09:00 AM - 04:30 PM", 8, Arrays.asList("pb-dl-service") ));
        addOffice(new GovtOffice( "pb-asr-sewa", "District Sewa Kendra - Amritsar", "Punjab", "Amritsar", "Sewa Kendra", "District Administrative Complex, Court Road, Amritsar", "143001", "0183-2226161", "sewakendra.asr@punjab.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 8, Arrays.asList("pb-caste-cert", "pb-domicile-cert", "pb-income-cert", "pb-senior-citizen", "pb-rural-cert") ));
        addOffice(new GovtOffice( "pb-jal-tehsil", "Tehsil Sub-Registrar & Fard Kendra - Jalandhar", "Punjab", "Jalandhar", "Tehsil / Sub-Registrar", "Tehsil Complex, Administrative Complex, Ladowali Road, Jalandhar", "144001", "0181-2224855", "tehsil.jal@punjab.gov.in", "Monday - Friday: 09:30 AM - 05:00 PM", 7, Arrays.asList("pb-fard-jamabandi", "pb-domicile-cert") ));
        addOffice(new GovtOffice( "pb-pat-sewa", "District Sewa Kendra - Patiala", "Punjab", "Patiala", "Sewa Kendra", "Mini Secretariat Complex, Sirhind Road, Patiala", "147001", "0175-2311300", "sewakendra.pta@punjab.gov.in", "Monday - Saturday: 09:00 AM - 05:00 PM", 7, Arrays.asList("pb-caste-cert", "pb-domicile-cert", "pb-income-cert", "pb-senior-citizen") ));
    }

    public void addOffice(GovtOffice o) {
        offices.put(o.getId(), o);
        DB.saveOffice(o);
    }

    public Optional<GovtOffice> getById(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(offices.get(id));
    }

    public List<GovtOffice> getAllOffices() { return new ArrayList<>(offices.values()); }

    public List<GovtOffice> filter(String state, String district, String serviceId) {
        return offices.values().stream().filter(o -> {
            if (state != null && !state.isEmpty() && !state.equalsIgnoreCase("All") && !o.getState().equalsIgnoreCase(state)) return false;
            if (district != null && !district.isEmpty() && !district.equalsIgnoreCase("All") && !o.getDistrict().equalsIgnoreCase(district)) return false;
            if (serviceId != null && !serviceId.isEmpty() && !o.getSupportedServices().contains(serviceId)) return false;
            return true;
        }).collect(Collectors.toList());
    }
}

class BookingRepository {
    private final Map<String, Booking> bookingsById = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> dailyTokenCounters = new ConcurrentHashMap<>();
    private final OfficeRepository officeRepository;

    public static final List<String> STANDARD_SLOT_TIMES = Arrays.asList(
        "09:00 AM - 10:30 AM", "10:30 AM - 12:00 PM", "12:00 PM - 01:30 PM", "02:00 PM - 03:30 PM", "03:30 PM - 05:00 PM"
    );
    public static final int DEFAULT_SLOT_CAPACITY = 8;

    public BookingRepository(OfficeRepository officeRepository) {
        this.officeRepository = officeRepository;
        seedInitialBookings();
    }

    private void seedInitialBookings() {
        String today = LocalDate.now().toString(), sfx = today.replace("-", "").substring(4);
        createSeededBooking("HR-GGM-" + sfx + "-001", "Aarav Sharma", "9812345678", "aarav.sharma@example.com", "4821", "Haryana", "Gurugram", "hr-ggm-saral", "Antyodaya SARAL Kendra & Citizen Facilitation Centre - Gurugram", "hr-caste-cert", "Scheduled Caste (SC) / Backward Class (BC) Certificate", today, "09:00 AM - 10:30 AM", 1, "COMPLETED");
        createSeededBooking("HR-GGM-" + sfx + "-002", "Pooja Verma", "9876543210", "pooja.verma@example.com", "7719", "Haryana", "Gurugram", "hr-ggm-saral", "Antyodaya SARAL Kendra & Citizen Facilitation Centre - Gurugram", "hr-domicile-cert", "Resident / Domicile Certificate (Haryana Domicile)", today, "09:00 AM - 10:30 AM", 2, "COMPLETED");
        createSeededBooking("HR-GGM-" + sfx + "-003", "Rajesh Yadav", "9811122334", "rajesh.yadav@example.com", "1092", "Haryana", "Gurugram", "hr-ggm-saral", "Antyodaya SARAL Kendra & Citizen Facilitation Centre - Gurugram", "hr-income-cert", "Income & Asset Certificate (EWS & General)", today, "10:30 AM - 12:00 PM", 1, "IN_PROGRESS");
        createSeededBooking("HR-GGM-" + sfx + "-004", "Simran Kaur", "9822233445", "simran.kaur@example.com", "6534", "Haryana", "Gurugram", "hr-ggm-saral", "Antyodaya SARAL Kendra & Citizen Facilitation Centre - Gurugram", "hr-ration-card", "New Smart Ration Card / Member Addition", today, "10:30 AM - 12:00 PM", 3, "BOOKED");
        createSeededBooking("PB-MOH-" + sfx + "-001", "Gurpreet Singh", "9872112233", "gurpreet.s@example.com", "9182", "Punjab", "SAS Nagar (Mohali)", "pb-moh-sewa", "District Sewa Kendra (Type-A) - SAS Nagar (Mohali)", "pb-caste-cert", "Scheduled Caste (SC) / Backward Class (BC) Certificate", today, "09:00 AM - 10:30 AM", 1, "COMPLETED");
        createSeededBooking("PB-MOH-" + sfx + "-002", "Harmanpreet Kaur", "9872334455", "harman.k@example.com", "3341", "Punjab", "SAS Nagar (Mohali)", "pb-moh-sewa", "District Sewa Kendra (Type-A) - SAS Nagar (Mohali)", "pb-domicile-cert", "Punjab Residence / Domicile Certificate", today, "09:00 AM - 10:30 AM", 2, "IN_PROGRESS");
    }

    private void createSeededBooking(String token, String name, String mobile, String email, String a4,
                                     String state, String dist, String officeId, String officeName,
                                     String srvId, String srvName, String date, String slotTime, int counter, String status) {
        String bookingId = "NGR-SEED-" + token;
        Booking b = new Booking(bookingId, token, name, mobile, email, a4, state, dist, officeId, officeName, srvId, srvName, date, slotTime, counter, status, LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), "Initial queue roster");
        bookingsById.put(b.getBookingId(), b);
        DB.saveBooking(b);
    }

    public List<Slot> getAvailableSlots(String officeId, String date, String serviceId) {
        List<Slot> slots = new ArrayList<>();
        int slotIdx = 1;
        for (String time : STANDARD_SLOT_TIMES) {
            int dbCount = DB.countSlotBookings(officeId, date, time);
            int bookedCount = dbCount >= 0 ? dbCount : (int) bookingsById.values().stream()
                .filter(b -> b.getOfficeId().equalsIgnoreCase(officeId) && b.getBookingDate().equals(date) && b.getSlotTime().equalsIgnoreCase(time) && !b.getStatus().equalsIgnoreCase("CANCELLED")).count();
            slots.add(new Slot("SLOT-0" + (slotIdx++), time, time.contains("AM") ? "Morning" : "Afternoon", DEFAULT_SLOT_CAPACITY, bookedCount));
        }
        return slots;
    }

    public synchronized Booking createBooking(String citizenName, String citizenMobile, String citizenEmail,
                                              String aadhaarLast4, String state, String district,
                                              String officeId, String serviceId, String bookingDate,
                                              String slotTime, String notes) {
        Optional<GovtOffice> officeOpt = officeRepository.getById(officeId);
        String officeName = officeOpt.map(GovtOffice::getName).orElse(officeId);
        int activeCounters = officeOpt.map(GovtOffice::getActiveCounters).orElse(4);

        int dbCount = DB.countSlotBookings(officeId, bookingDate, slotTime);
        long currentBooked = dbCount >= 0 ? dbCount : bookingsById.values().stream()
            .filter(b -> b.getOfficeId().equalsIgnoreCase(officeId) && b.getBookingDate().equals(bookingDate) && b.getSlotTime().equalsIgnoreCase(slotTime) && !b.getStatus().equalsIgnoreCase("CANCELLED")).count();

        if (currentBooked >= DEFAULT_SLOT_CAPACITY) {
            throw new IllegalStateException("Selected time slot is already fully booked. Please choose another slot.");
        }

        String officeKey = officeId + ":" + bookingDate;
        dailyTokenCounters.putIfAbsent(officeKey, new AtomicInteger(10));
        int tokenIndex = dailyTokenCounters.get(officeKey).incrementAndGet();

        String stateCode = state != null && state.equalsIgnoreCase("Punjab") ? "PB" : "HR";
        String distCode = district != null && district.length() >= 3 ? district.substring(0, 3).toUpperCase() : "CTR";
        String tokenNumber = String.format("%s-%s-%s-%03d", stateCode, distCode, bookingDate.replace("-", "").substring(4), tokenIndex);
        String bookingId = "NGR-" + (1000 + (int)(Math.random() * 9000)) + "-" + String.format("%03d", tokenIndex);
        int assignedCounter = (tokenIndex % activeCounters) + 1;

        Booking b = new Booking(bookingId, tokenNumber, citizenName, citizenMobile, citizenEmail, aadhaarLast4, state, district, officeId, officeName, serviceId, serviceId, bookingDate, slotTime, assignedCounter, "BOOKED", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), notes);
        bookingsById.put(bookingId, b);
        DB.saveBooking(b);
        return b;
    }

    public Optional<Booking> getByIdOrToken(String query) {
        if (query == null || query.trim().isEmpty()) return Optional.empty();
        String q = query.trim();
        if (bookingsById.containsKey(q)) return Optional.of(bookingsById.get(q));
        return bookingsById.values().stream().filter(b -> b.getTokenNumber().equalsIgnoreCase(q) || b.getCitizenMobile().equalsIgnoreCase(q)).findFirst();
    }

    public List<Booking> getBookingsForOfficeAndDate(String officeId, String date) {
        return bookingsById.values().stream().filter(b -> b.getOfficeId().equalsIgnoreCase(officeId) && b.getBookingDate().equals(date))
            .sorted(Comparator.comparing(Booking::getTokenNumber)).collect(Collectors.toList());
    }

    public QueueStatus getQueueStatus(String officeId, String date) {
        String officeName = officeRepository.getById(officeId).map(GovtOffice::getName).orElse("Government Facilitation Centre");
        List<Booking> dayBookings = getBookingsForOfficeAndDate(officeId, date);
        int waiting = 0, completed = 0, currentCounter = 1;
        String currentServingToken = null;

        for (Booking b : dayBookings) {
            if ("IN_PROGRESS".equalsIgnoreCase(b.getStatus())) {
                currentServingToken = b.getTokenNumber();
                currentCounter = b.getCounterNumber();
            } else if ("BOOKED".equalsIgnoreCase(b.getStatus()) || "CHECKED_IN".equalsIgnoreCase(b.getStatus())) waiting++;
            else if ("COMPLETED".equalsIgnoreCase(b.getStatus())) completed++;
        }

        if (currentServingToken == null) {
            Optional<Booking> first = dayBookings.stream().filter(b -> "BOOKED".equalsIgnoreCase(b.getStatus()) || "CHECKED_IN".equalsIgnoreCase(b.getStatus())).findFirst();
            if (first.isPresent()) {
                currentServingToken = "Ready to Call: " + first.get().getTokenNumber();
                currentCounter = first.get().getCounterNumber();
            } else currentServingToken = completed > 0 ? "All tokens served" : "No active tokens";
        }
        return new QueueStatus(officeId, officeName, date, currentServingToken, currentCounter, waiting, completed, dayBookings.size(), waiting * 8, dayBookings);
    }

    public synchronized boolean callNextToken(String officeId, String date, int counterNumber) {
        List<Booking> list = getBookingsForOfficeAndDate(officeId, date);
        for (Booking b : list) {
            if (b.getCounterNumber() == counterNumber && "IN_PROGRESS".equalsIgnoreCase(b.getStatus())) {
                b.setStatus("COMPLETED");
                DB.updateBookingStatus(b.getBookingId(), "COMPLETED", counterNumber);
            }
        }
        for (Booking b : list) {
            if ("BOOKED".equalsIgnoreCase(b.getStatus()) || "CHECKED_IN".equalsIgnoreCase(b.getStatus())) {
                b.setStatus("IN_PROGRESS");
                b.setCounterNumber(counterNumber);
                DB.updateBookingStatus(b.getBookingId(), "IN_PROGRESS", counterNumber);
                return true;
            }
        }
        return false;
    }

    public synchronized boolean markComplete(String idOrToken) {
        Optional<Booking> opt = getByIdOrToken(idOrToken);
        if (opt.isPresent()) {
            opt.get().setStatus("COMPLETED");
            DB.updateBookingStatus(opt.get().getBookingId(), "COMPLETED", opt.get().getCounterNumber());
            return true;
        }
        return false;
    }

    public synchronized boolean cancelBooking(String idOrToken) {
        Optional<Booking> opt = getByIdOrToken(idOrToken);
        if (opt.isPresent()) {
            opt.get().setStatus("CANCELLED");
            DB.updateBookingStatus(opt.get().getBookingId(), "CANCELLED", opt.get().getCounterNumber());
            return true;
        }
        return false;
    }

    public int getTotalBookingsCount() {
        int dbCount = DB.getTotalBookingsCount();
        return dbCount >= 0 ? dbCount : bookingsById.size();
    }
}


// ==================== ApiHandlers.java ====================

/**
 * REST API Controllers for NAGRIQ Citizen Services Portal
 */
class ApiHandlers {
    public static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
    }

    public static String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024]; int len;
            while ((len = is.read(buf)) != -1) baos.write(buf, 0, len);
            return baos.toString(StandardCharsets.UTF_8.name());
        }
    }

    public static Map<String, String> parseQueryParams(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isEmpty()) return map;
        for (String pair : query.split("&")) {
            int idx = pair.indexOf("=");
            if (idx > 0) {
                map.put(URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
            }
        }
        return map;
    }

    public static boolean handleCors(HttpExchange exchange, String methods) throws IOException {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", methods);
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            return true;
        }
        return false;
    }
}

class ServiceHandler implements HttpHandler {
    private final ServiceRepository repo;
    public ServiceHandler(ServiceRepository repo) { this.repo = repo; }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (ApiHandlers.handleCors(exchange, "GET, OPTIONS")) return;
        String path = exchange.getRequestURI().getPath();
        if (path.length() > "/api/services/".length()) {
            Optional<GovtService> opt = repo.getById(path.substring("/api/services/".length()));
            if (opt.isPresent()) ApiHandlers.sendJson(exchange, 200, JsonUtil.serviceToJson(opt.get()));
            else ApiHandlers.sendJson(exchange, 404, "{\"error\":\"Service not found\"}");
            return;
        }
        Map<String, String> q = ApiHandlers.parseQueryParams(exchange.getRequestURI().getQuery());
        ApiHandlers.sendJson(exchange, 200, JsonUtil.serviceListToJson(repo.searchAndFilter(q.get("state"), q.get("category"), q.get("q"))));
    }
}

class OfficeHandler implements HttpHandler {
    private final OfficeRepository repo;
    public OfficeHandler(OfficeRepository repo) { this.repo = repo; }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (ApiHandlers.handleCors(exchange, "GET, OPTIONS")) return;
        Map<String, String> p = ApiHandlers.parseQueryParams(exchange.getRequestURI().getQuery());
        ApiHandlers.sendJson(exchange, 200, JsonUtil.officeListToJson(repo.filter(p.get("state"), p.get("district"), p.get("serviceId"))));
    }
}

class SlotHandler implements HttpHandler {
    private final BookingRepository repo;
    public SlotHandler(BookingRepository repo) { this.repo = repo; }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (ApiHandlers.handleCors(exchange, "GET, OPTIONS")) return;
        Map<String, String> p = ApiHandlers.parseQueryParams(exchange.getRequestURI().getQuery());
        String officeId = p.get("officeId"), date = p.getOrDefault("date", LocalDate.now().toString());
        if (officeId == null || officeId.trim().isEmpty()) {
            ApiHandlers.sendJson(exchange, 400, "{\"error\":\"Missing required parameter 'officeId'\"}");
            return;
        }
        ApiHandlers.sendJson(exchange, 200, JsonUtil.slotListToJson(repo.getAvailableSlots(officeId, date, p.get("serviceId"))));
    }
}

class BookingHandler implements HttpHandler {
    private final BookingRepository repo;
    public BookingHandler(BookingRepository repo) { this.repo = repo; }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (ApiHandlers.handleCors(exchange, "GET, POST, DELETE, OPTIONS")) return;
        String method = exchange.getRequestMethod().toUpperCase(), path = exchange.getRequestURI().getPath();

        if ("POST".equals(method)) {
            Map<String, String> d = JsonUtil.parseSimpleJson(ApiHandlers.readRequestBody(exchange));
            if (d.get("citizenName") == null || d.get("citizenMobile") == null || d.get("officeId") == null ||
                d.get("serviceId") == null || d.get("bookingDate") == null || d.get("slotTime") == null) {
                ApiHandlers.sendJson(exchange, 400, "{\"error\":\"Missing required appointment fields\"}");
                return;
            }
            try {
                Booking b = repo.createBooking(d.get("citizenName"), d.get("citizenMobile"), d.get("citizenEmail"),
                    d.get("aadhaarLast4"), d.get("state"), d.get("district"), d.get("officeId"), d.get("serviceId"),
                    d.get("bookingDate"), d.get("slotTime"), d.get("notes"));
                ApiHandlers.sendJson(exchange, 201, JsonUtil.bookingToJson(b));
            } catch (IllegalStateException e) {
                ApiHandlers.sendJson(exchange, 409, "{\"error\":\"" + JsonUtil.escape(e.getMessage()) + "\"}");
            }
        } else if ("GET".equals(method) && path.length() > "/api/bookings/".length()) {
            Optional<Booking> opt = repo.getByIdOrToken(path.substring("/api/bookings/".length()));
            if (opt.isPresent()) ApiHandlers.sendJson(exchange, 200, JsonUtil.bookingToJson(opt.get()));
            else ApiHandlers.sendJson(exchange, 404, "{\"error\":\"Booking or token not found\"}");
        } else if ("DELETE".equals(method) && path.length() > "/api/bookings/".length()) {
            boolean done = repo.cancelBooking(path.substring("/api/bookings/".length()));
            ApiHandlers.sendJson(exchange, done ? 200 : 404, done ? "{\"success\":true,\"message\":\"Cancelled\"}" : "{\"error\":\"Not found\"}");
        }
    }
}

class QueueHandler implements HttpHandler {
    private final BookingRepository repo;
    public QueueHandler(BookingRepository repo) { this.repo = repo; }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (ApiHandlers.handleCors(exchange, "GET, POST, OPTIONS")) return;
        String method = exchange.getRequestMethod().toUpperCase(), path = exchange.getRequestURI().getPath();

        if ("GET".equals(method)) {
            Map<String, String> p = ApiHandlers.parseQueryParams(exchange.getRequestURI().getQuery());
            String officeId = p.getOrDefault("officeId", "hr-ggm-saral"), date = p.getOrDefault("date", LocalDate.now().toString());
            ApiHandlers.sendJson(exchange, 200, JsonUtil.queueStatusToJson(repo.getQueueStatus(officeId, date)));
        } else if ("POST".equals(method)) {
            Map<String, String> d = JsonUtil.parseSimpleJson(ApiHandlers.readRequestBody(exchange));
            if (path.endsWith("/call-next")) {
                String officeId = d.getOrDefault("officeId", "hr-ggm-saral"), date = d.getOrDefault("date", LocalDate.now().toString());
                int counter = 1;
                try { if (d.containsKey("counterNumber")) counter = Integer.parseInt(d.get("counterNumber")); } catch (NumberFormatException ignored) {}
                boolean called = repo.callNextToken(officeId, date, counter);
                ApiHandlers.sendJson(exchange, 200, "{\"success\":" + called + ",\"queue\":" + JsonUtil.queueStatusToJson(repo.getQueueStatus(officeId, date)) + "}");
            } else if (path.endsWith("/complete")) {
                String token = d.get("tokenNumber");
                boolean done = token != null && repo.markComplete(token);
                ApiHandlers.sendJson(exchange, done ? 200 : 404, "{\"success\":" + done + "}");
            }
        }
    }
}

class StatsHandler implements HttpHandler {
    private final ServiceRepository sRepo;
    private final OfficeRepository oRepo;
    private final BookingRepository bRepo;

    public StatsHandler(ServiceRepository s, OfficeRepository o, BookingRepository b) {
        this.sRepo = s; this.oRepo = o; this.bRepo = b;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        if (ApiHandlers.handleCors(exchange, "GET, OPTIONS")) return;
        String json = "{\"totalServices\":" + sRepo.getAllServices().size() +
                      ",\"totalOffices\":" + oRepo.getAllOffices().size() +
                      ",\"totalBookings\":" + bRepo.getTotalBookingsCount() +
                      ",\"statesCovered\":[\"Haryana\",\"Punjab\"],\"rtsComplianceRate\":98.4,\"avgWaitReductionMins\":45}";
        ApiHandlers.sendJson(exchange, 200, json);
    }
}
