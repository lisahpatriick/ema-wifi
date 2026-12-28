package ema.wifi;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small Java HTTP server for the EMA WiFi captive portal and its API. */
public final class PortalServer {
    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
    private static final Path WEB_ROOT = Path.of(".").toAbsolutePath().normalize();
    private static final List<PackagePlan> PACKAGES = List.of(
        new PackagePlan("hours12", "Masaa 12", "Saa 12", 500, "Tumia mtandao kwa masaa 12", false),
        new PackagePlan("hours24", "Masaa 24", "Saa 24", 1000, "Tumia mtandao siku nzima", true),
        new PackagePlan("monthly", "Mwezi 1", "Siku 30", 10000, "Tumia mtandao kwa siku 30", false)
    );

    private PortalServer() {}

    public static void main(String[] args) throws IOException {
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
        server.createContext("/portal", PortalServer::portalEntry);
        server.createContext("/", PortalServer::staticFile);
        server.setExecutor(null);
        server.start();
        System.out.printf("EMA WiFi portal is running at http://localhost:%d/%n", activePort);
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

    private static void checkout(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
            return;
        }
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String packageId = jsonField(body, "packageId");
        String phone = jsonField(body, "phone").replaceAll("\\D", "");
        String provider = jsonField(body, "provider").toUpperCase();
        boolean knownPackage = PACKAGES.stream().anyMatch(p -> p.id().equals(packageId));
        boolean knownProvider = Set.of("HALOPESA", "MPESA", "AIRTEL_MONEY", "MIXX_BY_YAS", "TPESA").contains(provider);
        if (!knownPackage || !knownProvider || !phone.matches("(?:255)?[6789]\\d{8}")) {
            sendJson(exchange, 400, "{\"error\":\"Angalia kifurushi, mtandao wa malipo na namba ya simu ya Tanzania.\"}");
            return;
        }
        // Payment must only be reported successful after a verified provider callback.
        sendJson(exchange, 503, "{\"error\":\"Gateway ya HaloPesa na mitandao mingine bado haijaunganishwa.\",\"payment_ready\":false}");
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
        Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"");
        Matcher matcher = pattern.matcher(json);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static void staticFile(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method not allowed", "text/plain; charset=utf-8");
            return;
        }
        String requestPath = exchange.getRequestURI().getPath();
        if (requestPath.equals("/")) requestPath = "/index.html";
        Path file = WEB_ROOT.resolve(requestPath.substring(1)).normalize();
        if (!file.startsWith(WEB_ROOT) || !Files.isRegularFile(file)) {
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

    private record PackagePlan(String id, String name, String duration, int price, String description, boolean popular) {}
}
