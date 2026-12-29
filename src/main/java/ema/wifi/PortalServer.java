package ema.wifi;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Small Java HTTP server for the Manuel Delebos WiFi captive portal and its API. */
public final class PortalServer {
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static final Path WEB_ROOT = Path.of(".").toAbsolutePath().normalize();
    private static final Path PAYMENT_STORE = Path.of(System.getenv().getOrDefault("PAYMENT_STORE", "data/payment-requests.tsv")).toAbsolutePath().normalize();
    private static final Path ADMIN_OWNER_STORE = Path.of(System.getenv().getOrDefault("ADMIN_OWNER_STORE", "data/admin-owner.txt")).toAbsolutePath().normalize();
    private static final String ADMIN_STORE_HEADER = "EMA_WIFI_ADMIN_V1";
    private static final int ADMIN_PASSWORD_ITERATIONS = 210_000;
    private static final int ADMIN_PASSWORD_BITS = 256;
    private static final int ADMIN_SESSION_HOURS = 8;
    private static final String SMS_WEBHOOK_URL = System.getenv("SMS_WEBHOOK_URL");
    private static final String ROUTER_WEBHOOK_URL = System.getenv("ROUTER_WEBHOOK_URL");
    private static final String SMS_WEBHOOK_AUTH = System.getenv("SMS_WEBHOOK_AUTH");
    private static final String ROUTER_WEBHOOK_AUTH = System.getenv("ROUTER_WEBHOOK_AUTH");
    private static final String AFRICAS_TALKING_USERNAME = System.getenv("AFRICAS_TALKING_USERNAME");
    private static final String AFRICAS_TALKING_API_KEY = System.getenv("AFRICAS_TALKING_API_KEY");
    private static final String AFRICAS_TALKING_SENDER_ID = System.getenv("AFRICAS_TALKING_SENDER_ID");
    private static final HttpClient OUTBOUND_CLIENT = HttpClient.newHttpClient();
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Map<String, AdminSession> ADMIN_SESSIONS = new ConcurrentHashMap<>();
    private static final List<PaymentRequest> PAYMENT_REQUESTS = new ArrayList<>();
    private static final List<PackagePlan> PACKAGES = List.of(
        new PackagePlan("hours12", "Masaa 12", "Saa 12", 500, "Tumia mtandao kwa masaa 12", false),
        new PackagePlan("hours24", "Masaa 24", "Saa 24", 1000, "Tumia mtandao siku nzima", false),
        new PackagePlan("monthly", "Mwezi 1", "Siku 30", 10000, "Tumia mtandao kwa siku 30", false)
    );

    private PortalServer() {}

    public static void main(String[] args) throws IOException {
        loadPaymentRequests();
        HttpServer server = null;
        int activePort = PORT;
        for (; activePort < PORT + 20; activePort++) {
            try {
                server = HttpServer.create(new InetSocketAddress(activePort), 0);
                break;
            } catch (BindException occupied) {
                // Try the next local port so another development server can stay open.
            }
        }
        if (server == null) {
            throw new BindException("Hakuna port iliyo huru kuanzia " + PORT + " hadi " + (PORT + 19));
        }
        server.createContext("/api/packages", PortalServer::packages);
        server.createContext("/api/checkout", PortalServer::checkout);
        server.createContext("/api/admin/login", PortalServer::adminLogin);
        server.createContext("/api/admin/logout", PortalServer::adminLogout);
        server.createContext("/api/admin/payments", PortalServer::adminPayments);
        server.createContext("/api/admin/setup", PortalServer::adminSetup);
        server.createContext("/api/admin/register", PortalServer::adminRegister);
        server.createContext("/api/admin/dashboard", PortalServer::adminDashboard);
        server.createContext("/api/admin/customers", PortalServer::adminCustomers);
        server.createContext("/api/admin/users", PortalServer::adminUsers);
        server.createContext("/api/customer/service", PortalServer::customerService);
        server.createContext("/api/status", PortalServer::status);
        server.createContext("/health", PortalServer::health);
        server.createContext("/admin", PortalServer::adminPage);
        server.createContext("/checkout", PortalServer::checkoutPage);
        server.createContext("/my-service", PortalServer::customerServicePage);
        server.createContext("/help", PortalServer::helpPage);
        server.createContext("/portal", PortalServer::portalEntry);
        server.createContext("/", PortalServer::staticFile);
        server.setExecutor(null);
        server.start();
        System.out.printf("Manuel Delebos WiFi portal is running at http://localhost:%d/%n", activePort);
    }

    private static void packages(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        StringBuilder json = new StringBuilder("{\"packages\":[");
        for (int i = 0; i < PACKAGES.size(); i++) {
            PackagePlan p = PACKAGES.get(i);
            if (i > 0) json.append(',');
            json.append("{\"id\":\"").append(p.id()).append("\",\"name\":\"").append(p.name())
                .append("\",\"duration\":\"").append(p.duration()).append("\",\"price\":")
                .append(p.price()).append(",\"description\":\"").append(p.description())
                .append("\",\"popular\":").append(p.popular()).append('}');
        }
        json.append("]}");
        sendJson(exchange, 200, json.toString());
    }

    private static void status(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        boolean smsConfigured = africasTalkingConfigured() || SMS_WEBHOOK_URL != null && !SMS_WEBHOOK_URL.isBlank();
        boolean routerConfigured = ROUTER_WEBHOOK_URL != null && !ROUTER_WEBHOOK_URL.isBlank();
        sendJson(exchange, 200,
            "{\"smsConfigured\":" + smsConfigured
                + ",\"routerConfigured\":" + routerConfigured
                + ",\"paymentGatewayConfigured\":false}");
    }

    private static void health(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        sendJson(exchange, 200, "{\"status\":\"ok\",\"paymentsStore\":\"" + jsonEscape(PAYMENT_STORE.toString()) + "\"}");
    }

    private static void checkout(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readNBytes(8193), StandardCharsets.UTF_8);
        if (body.length() > 8192) {
            sendJson(exchange, 413, "{\"error\":\"Ombi ni kubwa mno.\"}");
            return;
        }
        String packageId = jsonField(body, "packageId");
        String phone = jsonField(body, "phone").replaceAll("\\D", "");
        String transactionReference = jsonField(body, "transactionReference").trim().replaceAll("\\s", "");
        boolean knownPackage = PACKAGES.stream().anyMatch(p -> p.id().equals(packageId));
        if (!knownPackage || !phone.matches("(?:255)?[6789]\\d{8}")
            || !transactionReference.isEmpty() && !transactionReference.matches("[A-Za-z0-9]{6,32}")) {
            sendJson(exchange, 400, "{\"error\":\"Angalia kifurushi, namba ya simu na kumbukumbu ya muamala.\"}");
            return;
        }
        String normalizedPhone = phone.startsWith("255") ? phone : "255" + phone;
        PaymentRequest request = new PaymentRequest(
            UUID.randomUUID().toString(),
            Instant.now().toString(),
            packageId,
            normalizedPhone,
            transactionReference,
            PaymentStatus.PENDING
        );
        try {
            if (!savePaymentRequest(request)) {
                sendJson(exchange, 409, "{\"error\":\"Kumbukumbu hii ya muamala imetumika tayari.\"}");
                return;
            }
        } catch (IOException storageFailure) {
            reportStorageFailure(storageFailure);
            sendJson(exchange, 500, "{\"error\":\"Ombi halijahifadhiwa. Jaribu tena au wasiliana na msimamizi.\"}");
            return;
        }
        sendJson(exchange, 202,
            "{\"message\":\"Ombi limepokelewa na linasubiri uthibitisho wa msimamizi.\",\"payment_id\":\""
                + request.id() + "\",\"status\":\"PENDING\",\"sms_configured\":"
                + smsConfigured() + "}");
    }

    private static void customerService(HttpExchange exchange) throws IOException {
        if (!"/api/customer/service".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Njia haijapatikana.\",\"code\":\"service_not_found\"}");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readNBytes(4097), StandardCharsets.UTF_8);
        if (body.length() > 4096) {
            sendJson(exchange, 413, "{\"error\":\"Ombi ni kubwa mno.\",\"code\":\"request_too_large\"}");
            return;
        }
        String phone = jsonField(body, "phone").replaceAll("\\D", "");
        String reference = jsonField(body, "transactionReference").trim().replaceAll("\\s", "");
        if (!phone.matches("(?:255)?[6789]\\d{8}")
            || !reference.isEmpty() && !reference.matches("[A-Za-z0-9]{6,32}")) {
            sendJson(exchange, 400, "{\"error\":\"Angalia namba ya simu na kumbukumbu ya muamala.\",\"code\":\"service_invalid\"}");
            return;
        }
        String normalizedPhone = phone.startsWith("255") ? phone : "255" + phone;
        PaymentRequest matched;
        synchronized (PortalServer.class) {
            matched = PAYMENT_REQUESTS.stream()
                .filter(request -> request.phone().equals(normalizedPhone)
                    && (reference.isEmpty() || request.transactionReference().equalsIgnoreCase(reference)))
                .reduce((first, second) -> second)
                .orElse(null);
        }
        if (matched == null) {
            sendJson(exchange, 404, "{\"error\":\"Ombi halijapatikana.\",\"code\":\"service_not_found\"}");
            return;
        }
        PackagePlan plan = packageById(matched.packageId());
        sendJson(exchange, 200,
            "{\"service\":{\"packageName\":\"" + jsonEscape(plan.name())
                + "\",\"duration\":\"" + jsonEscape(plan.duration())
                + "\",\"amount\":" + plan.price()
                + ",\"createdAt\":\"" + jsonEscape(matched.createdAt())
                + "\",\"status\":\"" + matched.status() + "\"}}");
    }

    private static void adminPage(HttpExchange exchange) throws IOException {
        if (!isLoopback(exchange)) {
            sendText(exchange, 403, "Admin inapatikana kwenye kompyuta ya server pekee.", "text/plain; charset=utf-8");
            return;
        }
        if (!"/admin".equals(exchange.getRequestURI().getPath()) && !"/admin/".equals(exchange.getRequestURI().getPath())) {
            sendText(exchange, 404, "Haijapatikana", "text/plain; charset=utf-8");
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        Path page = WEB_ROOT.resolve("admin.html");
        if (!Files.isRegularFile(page)) {
            sendText(exchange, 500, "Ukurasa wa admin haujapatikana", "text/plain; charset=utf-8");
            return;
        }
        sendFile(exchange, page);
    }

    private static void helpPage(HttpExchange exchange) throws IOException {
        if (!"/help".equals(exchange.getRequestURI().getPath())
            && !"/help/".equals(exchange.getRequestURI().getPath())) {
            sendText(exchange, 404, "Haijapatikana", "text/plain; charset=utf-8");
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        Path page = WEB_ROOT.resolve("help.html");
        if (!Files.isRegularFile(page)) {
            sendText(exchange, 500, "Ukurasa wa msaada haujapatikana", "text/plain; charset=utf-8");
            return;
        }
        sendFile(exchange, page);
    }

    private static void customerServicePage(HttpExchange exchange) throws IOException {
        if (!"/my-service".equals(exchange.getRequestURI().getPath())
            && !"/my-service/".equals(exchange.getRequestURI().getPath())) {
            sendText(exchange, 404, "Haijapatikana", "text/plain; charset=utf-8");
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        Path page = WEB_ROOT.resolve("my-service.html");
        if (!Files.isRegularFile(page)) {
            sendText(exchange, 500, "Ukurasa wa huduma haujapatikana", "text/plain; charset=utf-8");
            return;
        }
        sendFile(exchange, page);
    }

    private static void checkoutPage(HttpExchange exchange) throws IOException {
        if (!"/checkout".equals(exchange.getRequestURI().getPath())
            && !"/checkout/".equals(exchange.getRequestURI().getPath())) {
            sendText(exchange, 404, "Haijapatikana", "text/plain; charset=utf-8");
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        Path page = WEB_ROOT.resolve("checkout.html");
        if (!Files.isRegularFile(page)) {
            sendText(exchange, 500, "Ukurasa wa malipo haujapatikana", "text/plain; charset=utf-8");
            return;
        }
        sendFile(exchange, page);
    }

    private static void adminSetup(HttpExchange exchange) throws IOException {
        if (!isLoopback(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"Admin inapatikana kwenye kompyuta ya server pekee.\"}");
            return;
        }
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        List<AdminAccount> accounts;
        try {
            accounts = readAdminAccounts();
        } catch (IOException invalidStore) {
            sendJson(exchange, 500, "{\"error\":\"Faili ya akaunti za admin haiwezi kusomwa. Wasiliana na msimamizi wa server.\"}");
            return;
        }
        String ownerName = accounts.stream()
            .filter(account -> account.role() == AdminRole.OWNER)
            .map(AdminAccount::name)
            .findFirst()
            .orElse("");
        sendJson(exchange, 200, "{\"registered\":" + !ownerName.isEmpty()
            + ",\"ownerName\":\"" + jsonEscape(ownerName) + "\"}");
    }

    private static synchronized void adminRegister(HttpExchange exchange) throws IOException {
        if (!isLoopback(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"Admin inapatikana kwenye kompyuta ya server pekee.\"}");
            return;
        }
        if (!"/api/admin/register".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Njia haijapatikana.\"}");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readNBytes(4097), StandardCharsets.UTF_8);
        if (body.length() > 4096) {
            sendJson(exchange, 413, "{\"error\":\"Ombi ni kubwa mno.\"}");
            return;
        }
        String ownerName = jsonField(body, "ownerName").trim();
        String password = jsonField(body, "password");
        if (!validAdminName(ownerName) || !validAdminPassword(password)) {
            sendJson(exchange, 400, "{\"error\":\"Weka jina sahihi na password yenye angalau herufi 12.\"}");
            return;
        }
        List<AdminAccount> accounts;
        try {
            accounts = readAdminAccounts();
        } catch (IOException invalidStore) {
            sendJson(exchange, 500, "{\"error\":\"Faili ya akaunti za admin haiwezi kusomwa.\"}");
            return;
        }
        if (accounts.stream().anyMatch(account -> account.role() == AdminRole.OWNER)) {
            sendJson(exchange, 409, "{\"error\":\"Usajili wa mmiliki tayari umekamilika.\"}");
            return;
        }
        AdminAccount owner;
        try {
            owner = createAdminAccount(ownerName, password, AdminRole.OWNER);
        } catch (GeneralSecurityException failure) {
            sendJson(exchange, 500, "{\"error\":\"Imeshindikana kuweka password kwa usalama.\"}");
            return;
        }
        accounts.add(owner);
        try {
            writeAdminAccounts(accounts);
        } catch (IOException storageFailure) {
            sendJson(exchange, 500, "{\"error\":\"Akaunti ya mmiliki haijahifadhiwa. Hakikisha server inaweza kuandika kwenye data/.\"}");
            return;
        }
        sendJson(exchange, 201, "{\"registered\":true,\"ownerName\":\"" + jsonEscape(ownerName) + "\"}");
    }

    private static void adminLogin(HttpExchange exchange) throws IOException {
        if (!isLoopback(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"Admin inapatikana kwenye kompyuta ya server pekee.\"}");
            return;
        }
        if (!"/api/admin/login".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Njia haijapatikana.\"}");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readNBytes(4097), StandardCharsets.UTF_8);
        if (body.length() > 4096) {
            sendJson(exchange, 413, "{\"error\":\"Ombi ni kubwa mno.\"}");
            return;
        }
        String password = jsonField(body, "password");
        if (!validAdminPassword(password)) {
            sendJson(exchange, 401, "{\"error\":\"Password ya admin si sahihi.\"}");
            return;
        }
        AdminAccount matched = null;
        try {
            for (AdminAccount account : readAdminAccounts()) {
                if (verifyAdminPassword(password, account)) matched = account;
            }
        } catch (IOException invalidStore) {
            sendJson(exchange, 500, "{\"error\":\"Faili ya akaunti za admin haiwezi kusomwa.\"}");
            return;
        } catch (GeneralSecurityException failure) {
            sendJson(exchange, 500, "{\"error\":\"Imeshindikana kuthibitisha password kwa usalama.\"}");
            return;
        }
        if (matched == null) {
            sendJson(exchange, 401, "{\"error\":\"Password ya admin si sahihi.\"}");
            return;
        }
        String token = createAdminSession(matched);
        sendJson(exchange, 200, "{\"token\":\"" + token + "\",\"name\":\""
            + jsonEscape(matched.name()) + "\",\"role\":\"" + matched.role() + "\"}");
    }

    private static void adminLogout(HttpExchange exchange) throws IOException {
        if (!isLoopback(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"Admin inapatikana kwenye kompyuta ya server pekee.\"}");
            return;
        }
        if (!"/api/admin/logout".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Njia haijapatikana.\"}");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String token = bearerToken(exchange);
        if (token != null) ADMIN_SESSIONS.remove(token);
        sendJson(exchange, 200, "{\"loggedOut\":true}");
    }

    private static void adminDashboard(HttpExchange exchange) throws IOException {
        if (!requireAdmin(exchange)) return;
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        AdminSession currentSession = sessionFor(exchange);
        if (currentSession == null) {
            sendJson(exchange, 401, "{\"error\":\"Tafadhali ingia tena kwenye akaunti ya admin.\"}");
            return;
        }
        AdminAccount currentAdmin = currentSession.account();
        int pending = 0;
        int confirmed = 0;
        int rejected = 0;
        long confirmedRevenue = 0;
        Map<String, Boolean> customers = new LinkedHashMap<>();
        synchronized (PortalServer.class) {
            for (PaymentRequest request : PAYMENT_REQUESTS) {
                customers.put(request.phone(), Boolean.TRUE);
                PackagePlan plan = packageById(request.packageId());
                switch (request.status()) {
                    case PENDING -> pending++;
                    case CONFIRMED -> {
                        confirmed++;
                        confirmedRevenue += plan.price();
                    }
                    case REJECTED -> rejected++;
                }
            }
        }
        boolean smsConfigured = africasTalkingConfigured() || SMS_WEBHOOK_URL != null && !SMS_WEBHOOK_URL.isBlank();
        boolean routerConfigured = ROUTER_WEBHOOK_URL != null && !ROUTER_WEBHOOK_URL.isBlank();
        sendJson(exchange, 200,
            "{\"ownerName\":\"" + jsonEscape(currentAdmin.name()) + "\",\"role\":\"" + currentAdmin.role() + "\","
                + "\"customers\":" + customers.size() + ",\"pendingPayments\":" + pending
                + ",\"confirmedPayments\":" + confirmed + ",\"rejectedPayments\":" + rejected
                + ",\"confirmedRevenue\":" + confirmedRevenue + ",\"packageCount\":" + PACKAGES.size()
                + ",\"smsConfigured\":" + smsConfigured + ",\"routerConfigured\":" + routerConfigured
                + ",\"paymentGatewayConfigured\":false}");
    }

    private static void adminCustomers(HttpExchange exchange) throws IOException {
        if (!requireAdmin(exchange)) return;
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        Map<String, List<PaymentRequest>> customers = new LinkedHashMap<>();
        synchronized (PortalServer.class) {
            for (PaymentRequest request : PAYMENT_REQUESTS) {
                customers.computeIfAbsent(request.phone(), ignored -> new ArrayList<>()).add(request);
            }
        }
        StringBuilder json = new StringBuilder("{\"customers\":[");
        boolean first = true;
        for (Map.Entry<String, List<PaymentRequest>> entry : customers.entrySet()) {
            List<PaymentRequest> requests = entry.getValue();
            PaymentRequest latest = requests.get(requests.size() - 1);
            int confirmed = (int) requests.stream().filter(request -> request.status() == PaymentStatus.CONFIRMED).count();
            int pending = (int) requests.stream().filter(request -> request.status() == PaymentStatus.PENDING).count();
            if (!first) json.append(',');
            first = false;
            json.append("{\"phone\":\"+").append(entry.getKey()).append("\",\"role\":\"MTEJA\",")
                .append("\"payments\":").append(requests.size())
                .append(",\"confirmedPayments\":").append(confirmed)
                .append(",\"pendingPayments\":").append(pending)
                .append(",\"lastSeen\":\"").append(jsonEscape(latest.createdAt()))
                .append("\",\"lastStatus\":\"").append(latest.status()).append("\"}");
        }
        sendJson(exchange, 200, json.append("]}").toString());
    }

    private static synchronized void adminUsers(HttpExchange exchange) throws IOException {
        AdminSession session = requireOwner(exchange);
        if (session == null) return;
        if (!"/api/admin/users".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Njia haijapatikana.\"}");
            return;
        }
        if ("GET".equals(exchange.getRequestMethod())) {
            List<AdminAccount> accounts;
            try {
                accounts = readAdminAccounts();
            } catch (IOException invalidStore) {
                sendJson(exchange, 500, "{\"error\":\"Faili ya akaunti za admin haiwezi kusomwa.\"}");
                return;
            }
            StringBuilder json = new StringBuilder("{\"admins\":[");
            boolean first = true;
            for (AdminAccount account : accounts) {
                if (!first) json.append(',');
                first = false;
                json.append("{\"name\":\"").append(jsonEscape(account.name()))
                    .append("\",\"role\":\"").append(account.role()).append("\"}");
            }
            sendJson(exchange, 200, json.append("]}").toString());
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readNBytes(4097), StandardCharsets.UTF_8);
        if (body.length() > 4096) {
            sendJson(exchange, 413, "{\"error\":\"Ombi ni kubwa mno.\"}");
            return;
        }
        String name = jsonField(body, "name").trim();
        String password = jsonField(body, "password");
        if (!validAdminName(name) || !validAdminPassword(password)) {
            sendJson(exchange, 400, "{\"error\":\"Weka jina sahihi na password yenye angalau herufi 12.\"}");
            return;
        }
        List<AdminAccount> accounts;
        try {
            accounts = readAdminAccounts();
        } catch (IOException invalidStore) {
            sendJson(exchange, 500, "{\"error\":\"Faili ya akaunti za admin haiwezi kusomwa.\"}");
            return;
        }
        if (accounts.stream().anyMatch(account -> account.name().equalsIgnoreCase(name))) {
            sendJson(exchange, 409, "{\"error\":\"Jina hili tayari linatumika.\"}");
            return;
        }
        try {
            for (AdminAccount account : accounts) {
                if (verifyAdminPassword(password, account)) {
                    sendJson(exchange, 409, "{\"error\":\"Tumia password tofauti na za akaunti zilizopo.\"}");
                    return;
                }
            }
            accounts.add(createAdminAccount(name, password, AdminRole.ADMIN));
        } catch (GeneralSecurityException failure) {
            sendJson(exchange, 500, "{\"error\":\"Imeshindikana kuweka password kwa usalama.\"}");
            return;
        }
        try {
            writeAdminAccounts(accounts);
        } catch (IOException storageFailure) {
            sendJson(exchange, 500, "{\"error\":\"Akaunti haijahifadhiwa. Hakikisha server inaweza kuandika kwenye data/.\"}");
            return;
        }
        sendJson(exchange, 201, "{\"name\":\"" + jsonEscape(name) + "\",\"role\":\"ADMIN\"}");
    }

    private static boolean requireAdmin(HttpExchange exchange) throws IOException {
        if (!isLoopback(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"Admin inapatikana kwenye kompyuta ya server pekee.\"}");
            return false;
        }
        if (sessionFor(exchange) == null) {
            sendJson(exchange, 401, "{\"error\":\"Tafadhali ingia tena kwenye akaunti ya admin.\"}");
            return false;
        }
        return true;
    }

    private static AdminSession requireOwner(HttpExchange exchange) throws IOException {
        if (!requireAdmin(exchange)) return null;
        AdminSession session = sessionFor(exchange);
        if (session == null) {
            sendJson(exchange, 401, "{\"error\":\"Tafadhali ingia tena kwenye akaunti ya admin.\"}");
            return null;
        }
        if (session.account().role() != AdminRole.OWNER) {
            sendJson(exchange, 403, "{\"error\":\"Mmiliki pekee ndiye anayeweza kusimamia akaunti za admin.\"}");
            return null;
        }
        return session;
    }

    private static AdminSession sessionFor(HttpExchange exchange) {
        String token = bearerToken(exchange);
        if (token == null) return null;
        AdminSession session = ADMIN_SESSIONS.get(token);
        if (session != null && !session.expiresAt().isAfter(Instant.now())) {
            ADMIN_SESSIONS.remove(token, session);
            return null;
        }
        return session;
    }

    private static String bearerToken(HttpExchange exchange) {
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        String token = authorization.substring("Bearer ".length()).trim();
        return token.isEmpty() ? null : token;
    }

    private static String createAdminSession(AdminAccount account) {
        byte[] tokenBytes = new byte[32];
        SECURE_RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        Arrays.fill(tokenBytes, (byte) 0);
        ADMIN_SESSIONS.put(token, new AdminSession(account, Instant.now().plusSeconds(ADMIN_SESSION_HOURS * 3600L)));
        return token;
    }

    private static boolean validAdminName(String name) {
        return name.length() >= 2 && name.length() <= 60
            && name.chars().noneMatch(character -> Character.isISOControl(character));
    }

    private static boolean validAdminPassword(String password) {
        return password.length() >= 12 && password.length() <= 256;
    }

    private static AdminAccount createAdminAccount(String name, String password, AdminRole role)
        throws GeneralSecurityException {
        byte[] salt = new byte[16];
        SECURE_RANDOM.nextBytes(salt);
        char[] passwordChars = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(passwordChars, salt, ADMIN_PASSWORD_ITERATIONS, ADMIN_PASSWORD_BITS);
        byte[] hash = null;
        try {
            hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return new AdminAccount(
                name,
                role,
                Base64.getUrlEncoder().withoutPadding().encodeToString(salt),
                Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
            );
        } finally {
            spec.clearPassword();
            Arrays.fill(passwordChars, '\0');
            Arrays.fill(salt, (byte) 0);
            if (hash != null) Arrays.fill(hash, (byte) 0);
        }
    }

    private static boolean verifyAdminPassword(String password, AdminAccount account) throws GeneralSecurityException {
        byte[] salt;
        byte[] expectedHash;
        try {
            salt = Base64.getUrlDecoder().decode(account.salt());
            expectedHash = Base64.getUrlDecoder().decode(account.passwordHash());
        } catch (IllegalArgumentException invalidEncoding) {
            throw new GeneralSecurityException("Admin account credentials are malformed.", invalidEncoding);
        }
        char[] passwordChars = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(passwordChars, salt, ADMIN_PASSWORD_ITERATIONS, ADMIN_PASSWORD_BITS);
        byte[] suppliedHash = null;
        try {
            suppliedHash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return MessageDigest.isEqual(expectedHash, suppliedHash);
        } finally {
            spec.clearPassword();
            Arrays.fill(passwordChars, '\0');
            Arrays.fill(salt, (byte) 0);
            Arrays.fill(expectedHash, (byte) 0);
            if (suppliedHash != null) Arrays.fill(suppliedHash, (byte) 0);
        }
    }

    private static List<AdminAccount> readAdminAccounts() throws IOException {
        if (!Files.isRegularFile(ADMIN_OWNER_STORE)) return new ArrayList<>();
        List<String> lines = Files.readAllLines(ADMIN_OWNER_STORE, StandardCharsets.UTF_8);
        if (lines.isEmpty()) return new ArrayList<>();
        if (!ADMIN_STORE_HEADER.equals(lines.get(0))) {
            if (lines.size() == 1) return new ArrayList<>();
            throw new IOException("Faili ya akaunti za admin haijatambulika.");
        }
        List<AdminAccount> accounts = new ArrayList<>();
        boolean ownerFound = false;
        for (int index = 1; index < lines.size(); index++) {
            String[] fields = lines.get(index).split("\\t", -1);
            if (fields.length != 4) throw new IOException("Rekodi ya akaunti za admin imeharibika.");
            try {
                AdminRole role = AdminRole.valueOf(fields[0]);
                String name = new String(Base64.getUrlDecoder().decode(fields[1]), StandardCharsets.UTF_8);
                byte[] salt = Base64.getUrlDecoder().decode(fields[2]);
                byte[] hash = Base64.getUrlDecoder().decode(fields[3]);
                if (!validAdminName(name) || salt.length != 16 || hash.length != ADMIN_PASSWORD_BITS / 8) {
                    throw new IllegalArgumentException("Invalid admin credential record.");
                }
                if (role == AdminRole.OWNER && ownerFound) throw new IllegalArgumentException("Duplicate owner.");
                ownerFound |= role == AdminRole.OWNER;
                accounts.add(new AdminAccount(name, role, fields[2], fields[3]));
            } catch (IllegalArgumentException invalidRecord) {
                throw new IOException("Rekodi ya akaunti za admin imeharibika.", invalidRecord);
            }
        }
        return accounts;
    }

    private static void writeAdminAccounts(List<AdminAccount> accounts) throws IOException {
        Files.createDirectories(ADMIN_OWNER_STORE.getParent());
        List<String> lines = new ArrayList<>();
        lines.add(ADMIN_STORE_HEADER);
        for (AdminAccount account : accounts) {
            String encodedName = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(account.name().getBytes(StandardCharsets.UTF_8));
            lines.add(account.role() + "\t" + encodedName + "\t" + account.salt() + "\t" + account.passwordHash());
        }
        Path temporary = ADMIN_OWNER_STORE.resolveSibling(ADMIN_OWNER_STORE.getFileName() + ".tmp");
        try {
            Files.write(temporary, lines, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, ADMIN_OWNER_STORE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, ADMIN_OWNER_STORE, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static PackagePlan packageById(String packageId) {
        return PACKAGES.stream()
            .filter(plan -> plan.id().equals(packageId))
            .findFirst()
            .orElseThrow();
    }

    private static void adminPayments(HttpExchange exchange) throws IOException {
        if (!requireAdmin(exchange)) return;

        String path = exchange.getRequestURI().getPath();
        if ("/api/admin/payments".equals(path) && "GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 200, paymentRequestsJson());
            return;
        }
        Matcher action = Pattern.compile("^/api/admin/payments/([0-9a-fA-F-]{36})/(confirm|reject)$").matcher(path);
        if (action.matches() && "POST".equals(exchange.getRequestMethod())) {
            PaymentStatus status = "confirm".equals(action.group(2)) ? PaymentStatus.CONFIRMED : PaymentStatus.REJECTED;
            try {
                if (updatePaymentStatus(action.group(1), status)) {
                    if (status == PaymentStatus.CONFIRMED) {
                        findPaymentRequest(action.group(1)).ifPresent(PortalServer::notifyConfirmedPayment);
                    }
                    sendJson(exchange, 200, "{\"status\":\"" + status + "\"}");
                } else {
                    sendJson(exchange, 409, "{\"error\":\"Ombi halipo au tayari limehakikiwa.\"}");
                }
            } catch (IllegalArgumentException invalidId) {
                sendJson(exchange, 400, "{\"error\":\"Namba ya ombi si sahihi.\"}");
            } catch (IOException storageFailure) {
                reportStorageFailure(storageFailure);
                sendJson(exchange, 500, "{\"error\":\"Hali ya ombi haijahifadhiwa. Jaribu tena.\"}");
            }
            return;
        }
        sendJson(exchange, 405, "{\"error\":\"Njia au kitendo hakiruhusiwi.\"}");
    }

    private static boolean isLoopback(HttpExchange exchange) {
        InetAddress address = exchange.getRemoteAddress().getAddress();
        return address != null && address.isLoopbackAddress();
    }

    private static synchronized void loadPaymentRequests() throws IOException {
        if (!Files.exists(PAYMENT_STORE)) return;
        List<PaymentRequest> loaded = new ArrayList<>();
        for (String line : Files.readAllLines(PAYMENT_STORE, StandardCharsets.UTF_8)) {
            String[] fields = line.split("\\t", -1);
            if (fields.length != 6) {
                throw new IOException("Rekodi ya malipo imeharibika kwenye " + PAYMENT_STORE);
            }
            try {
                PaymentRequest request = new PaymentRequest(
                    UUID.fromString(fields[0]).toString(),
                    Instant.parse(fields[1]).toString(),
                    fields[2],
                    fields[3],
                    fields[4],
                    PaymentStatus.valueOf(fields[5])
                );
                boolean knownPackage = PACKAGES.stream().anyMatch(plan -> plan.id().equals(request.packageId()));
                if (!knownPackage || !request.phone().matches("255[6789]\\d{8}")
                    || !request.transactionReference().isEmpty()
                        && !request.transactionReference().matches("[A-Za-z0-9]{6,32}")) {
                    throw new IllegalArgumentException("Rekodi ya malipo si sahihi");
                }
                loaded.add(request);
            } catch (IllegalArgumentException invalidRecord) {
                throw new IOException("Rekodi ya malipo imeharibika kwenye " + PAYMENT_STORE, invalidRecord);
            }
        }
        PAYMENT_REQUESTS.addAll(loaded);
    }

    private static synchronized boolean savePaymentRequest(PaymentRequest request) throws IOException {
        if (!request.transactionReference().isEmpty() && PAYMENT_REQUESTS.stream().anyMatch(existing ->
            existing.transactionReference().equalsIgnoreCase(request.transactionReference()))) {
            return false;
        }
        List<PaymentRequest> updated = new ArrayList<>(PAYMENT_REQUESTS);
        updated.add(request);
        persistPaymentRequests(updated);
        PAYMENT_REQUESTS.add(request);
        return true;
    }

    private static synchronized boolean updatePaymentStatus(String id, PaymentStatus status) throws IOException {
        UUID requestId = UUID.fromString(id);
        List<PaymentRequest> updated = new ArrayList<>(PAYMENT_REQUESTS.size());
        boolean changed = false;
        for (PaymentRequest request : PAYMENT_REQUESTS) {
            if (request.id().equals(requestId.toString()) && request.status() == PaymentStatus.PENDING) {
                updated.add(request.withStatus(status));
                changed = true;
            } else {
                updated.add(request);
            }
        }
        if (changed) {
            persistPaymentRequests(updated);
            PAYMENT_REQUESTS.clear();
            PAYMENT_REQUESTS.addAll(updated);
        }
        return changed;
    }

    private static synchronized Optional<PaymentRequest> findPaymentRequest(String id) {
        return PAYMENT_REQUESTS.stream()
            .filter(request -> request.id().equals(id) && request.status() == PaymentStatus.CONFIRMED)
            .findFirst();
    }

    private static void persistPaymentRequests(List<PaymentRequest> requests) throws IOException {
        Path parent = PAYMENT_STORE.getParent();
        Files.createDirectories(parent);
        Path temporary = PAYMENT_STORE.resolveSibling(PAYMENT_STORE.getFileName() + ".tmp");
        StringBuilder content = new StringBuilder();
        for (PaymentRequest request : requests) {
            content.append(request.id()).append('\t')
                .append(request.createdAt()).append('\t')
                .append(request.packageId()).append('\t')
                .append(request.phone()).append('\t')
                .append(request.transactionReference()).append('\t')
                .append(request.status()).append('\n');
        }
        Files.writeString(temporary, content, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, PAYMENT_STORE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, PAYMENT_STORE, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void reportStorageFailure(IOException failure) {
        System.err.println("Imeshindikana kuhifadhi maombi ya malipo: " + failure.getMessage());
        failure.printStackTrace(System.err);
    }

    private static void notifyConfirmedPayment(PaymentRequest request) {
        PackagePlan plan = PACKAGES.stream()
            .filter(packagePlan -> packagePlan.id().equals(request.packageId()))
            .findFirst()
            .orElseThrow();
        String event = "{\"event\":\"payment.confirmed\",\"paymentId\":\"" + jsonEscape(request.id())
            + "\",\"phone\":\"" + jsonEscape(request.phone())
            + "\",\"packageId\":\"" + jsonEscape(request.packageId())
            + "\",\"packageName\":\"" + jsonEscape(plan.name())
            + "\",\"duration\":\"" + jsonEscape(plan.duration())
            + "\",\"amount\":" + plan.price()
            + ",\"transactionReference\":\"" + jsonEscape(request.transactionReference()) + "\"}";

        if (africasTalkingConfigured()) {
            sendAfricaTalkingSms(request, plan);
        } else if (SMS_WEBHOOK_URL != null && !SMS_WEBHOOK_URL.isBlank()) {
            String sms = "{\"event\":\"sms.send\",\"to\":\"+" + jsonEscape(request.phone())
                + "\",\"message\":\"Malipo yako ya Manuel Delebos WiFi yamehakikishwa. Kifurushi: "
                + jsonEscape(plan.name()) + ".\"}";
            postWebhook(SMS_WEBHOOK_URL, SMS_WEBHOOK_AUTH, sms);
        }
        if (ROUTER_WEBHOOK_URL != null && !ROUTER_WEBHOOK_URL.isBlank()) {
            postWebhook(ROUTER_WEBHOOK_URL, ROUTER_WEBHOOK_AUTH, event);
        }
    }

    private static boolean africasTalkingConfigured() {
        return AFRICAS_TALKING_USERNAME != null && !AFRICAS_TALKING_USERNAME.isBlank()
            && AFRICAS_TALKING_API_KEY != null && !AFRICAS_TALKING_API_KEY.isBlank();
    }

    private static boolean smsConfigured() {
        return africasTalkingConfigured()
            || SMS_WEBHOOK_URL != null && !SMS_WEBHOOK_URL.isBlank();
    }

    private static void sendAfricaTalkingSms(PaymentRequest request, PackagePlan plan) {
        try {
            String message = "Malipo yako ya Manuel Delebos WiFi yamehakikishwa. Kifurushi: "
                + plan.name() + " (" + plan.duration() + ").";
            String form = "username=" + encodeForm(AFRICAS_TALKING_USERNAME)
                + "&to=" + encodeForm("+" + request.phone())
                + "&message=" + encodeForm(message);
            if (AFRICAS_TALKING_SENDER_ID != null && !AFRICAS_TALKING_SENDER_ID.isBlank()) {
                form += "&from=" + encodeForm(AFRICAS_TALKING_SENDER_ID);
            }
            HttpRequest httpRequest = HttpRequest.newBuilder(
                    URI.create("https://api.africastalking.com/version1/messaging"))
                .timeout(Duration.ofSeconds(10))
                .header("apiKey", AFRICAS_TALKING_API_KEY)
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = OUTBOUND_CLIENT.send(
                httpRequest,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                System.err.println("Africa's Talking SMS imekataa ombi: status=" + response.statusCode());
            }
        } catch (Exception failure) {
            System.err.println("Africa's Talking SMS imeshindikana: " + failure.getMessage());
        }
    }

    private static String encodeForm(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void postWebhook(String url, String authorization, String body) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            if (authorization != null && !authorization.isBlank()) {
                builder.header("Authorization", authorization);
            }
            HttpResponse<String> response = OUTBOUND_CLIENT.send(
                builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            );
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                System.err.println("Webhook imekataa ombi: " + url + " status=" + response.statusCode());
            }
        } catch (Exception failure) {
            System.err.println("Webhook imeshindikana: " + url + " (" + failure.getMessage() + ")");
        }
    }

    private static synchronized String paymentRequestsJson() {
        StringBuilder json = new StringBuilder("{\"payments\":[");
        for (int i = 0; i < PAYMENT_REQUESTS.size(); i++) {
            PaymentRequest request = PAYMENT_REQUESTS.get(i);
            PackagePlan plan = PACKAGES.stream().filter(p -> p.id().equals(request.packageId())).findFirst().orElseThrow();
            if (i > 0) json.append(',');
            json.append("{\"id\":\"").append(request.id())
                .append("\",\"createdAt\":\"").append(request.createdAt())
                .append("\",\"packageName\":\"").append(jsonEscape(plan.name()))
                .append("\",\"duration\":\"").append(jsonEscape(plan.duration()))
                .append("\",\"amount\":").append(plan.price())
                .append(",\"phone\":\"").append(request.phone())
                .append("\",\"transactionReference\":\"").append(request.transactionReference())
                .append("\",\"status\":\"").append(request.status()).append("\"}");
        }
        return json.append("]}").toString();
    }

    private static String jsonEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void sendFile(HttpExchange exchange, Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    /** Landing URL that a router's captive portal can redirect customers to. */
    private static void portalEntry(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        Path index = WEB_ROOT.resolve("index.html");
        if (!Files.isRegularFile(index)) {
            sendText(exchange, 500, "Ukurasa wa portal haujapatikana", "text/plain; charset=utf-8");
            return;
        }
        byte[] bytes = Files.readAllBytes(index);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String jsonField(String json, String key) {
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher matcher = pattern.matcher(json);
        if (!matcher.find()) return "";
        try {
            return decodeJsonString(matcher.group(1));
        } catch (IllegalArgumentException invalidString) {
            return "";
        }
    }

    private static String decodeJsonString(String value) {
        StringBuilder decoded = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character != '\\') {
                if (Character.isISOControl(character)) throw new IllegalArgumentException("Invalid JSON string.");
                decoded.append(character);
                continue;
            }
            if (++index >= value.length()) throw new IllegalArgumentException("Invalid JSON escape.");
            char escaped = value.charAt(index);
            switch (escaped) {
                case '"', '\\', '/' -> decoded.append(escaped);
                case 'b' -> decoded.append('\b');
                case 'f' -> decoded.append('\f');
                case 'n' -> decoded.append('\n');
                case 'r' -> decoded.append('\r');
                case 't' -> decoded.append('\t');
                case 'u' -> {
                    if (index + 4 >= value.length()) throw new IllegalArgumentException("Invalid JSON unicode escape.");
                    int codeUnit = 0;
                    for (int digitIndex = 1; digitIndex <= 4; digitIndex++) {
                        int digit = Character.digit(value.charAt(index + digitIndex), 16);
                        if (digit < 0) throw new IllegalArgumentException("Invalid JSON unicode escape.");
                        codeUnit = codeUnit * 16 + digit;
                    }
                    decoded.append((char) codeUnit);
                    index += 4;
                }
                default -> throw new IllegalArgumentException("Invalid JSON escape.");
            }
        }
        return decoded.toString();
    }

    private static void staticFile(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        String requestPath = exchange.getRequestURI().getPath();
        if (requestPath.equals("/")) requestPath = "/index.html";
        Path file = WEB_ROOT.resolve(requestPath.substring(1)).normalize();
        Path assetsRoot = WEB_ROOT.resolve("assets");
        boolean publicFile = file.equals(WEB_ROOT.resolve("index.html")) || file.startsWith(assetsRoot);
        if (!file.startsWith(WEB_ROOT) || !publicFile || !Files.isRegularFile(file)) {
            sendText(exchange, 404, "Haijapatikana", "text/plain; charset=utf-8");
            return;
        }
        String fileName = file.getFileName().toString().toLowerCase();
        String type = switch (fileName.substring(fileName.lastIndexOf('.') + 1)) {
            case "html" -> "text/html; charset=utf-8";
            case "css" -> "text/css; charset=utf-8";
            case "js" -> "text/javascript; charset=utf-8";
            default -> Files.probeContentType(file) == null ? "application/octet-stream" : Files.probeContentType(file);
        };
        byte[] bytes = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        sendText(exchange, status, body, "application/json; charset=utf-8");
    }

    private static void sendText(HttpExchange exchange, int status, String body, String contentType) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private enum PaymentStatus {
        PENDING,
        CONFIRMED,
        REJECTED
    }

    private enum AdminRole {
        OWNER,
        ADMIN
    }

    private record AdminAccount(String name, AdminRole role, String salt, String passwordHash) {}

    private record AdminSession(AdminAccount account, Instant expiresAt) {}

    private record PaymentRequest(
        String id,
        String createdAt,
        String packageId,
        String phone,
        String transactionReference,
        PaymentStatus status
    ) {
        private PaymentRequest withStatus(PaymentStatus newStatus) {
            return new PaymentRequest(id, createdAt, packageId, phone, transactionReference, newStatus);
        }
    }

    private record PackagePlan(String id, String name, String duration, int price, String description, boolean popular) {}
}
