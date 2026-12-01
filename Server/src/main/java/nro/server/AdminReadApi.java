package nro.server;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import nro.jdbc.DBService;
import nro.models.map.Zone;
import nro.models.player.NPoint;
import nro.models.player.Player;
import nro.utils.Log;

final class AdminReadApi {
    private static final Gson JSON = new Gson();
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 18081;
    private static final int MAX_EXP_BODY_BYTES = 1024;
    private static final String EXP_PATH = "/api/config/exp";

    private AdminReadApi() {
    }

    static HttpServer start(Client clients) throws IOException {
        String token = System.getenv("NRO_ADMIN_API_TOKEN");
        if (token == null || token.isBlank()) {
            return null;
        }
        if (!token.matches("[A-Za-z0-9._~-]{32,256}")) {
            throw new IllegalArgumentException("NRO_ADMIN_API_TOKEN must be 32-256 URL-safe characters.");
        }

        byte[] authorization = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
        HttpServer server = HttpServer.create(new InetSocketAddress(HOST, PORT), 16);
        server.createContext("/", exchange -> handle(exchange, clients, authorization));
        server.start();
        System.out.println("Admin API: http://" + HOST + ":" + PORT);
        return server;
    }

    private static void handle(HttpExchange exchange, Client clients, byte[] authorization) throws IOException {
        try (exchange) {
            List<String> headers = exchange.getRequestHeaders().get("Authorization");
            if (headers == null || headers.size() != 1 || !MessageDigest.isEqual(
                    authorization, headers.get(0).getBytes(StandardCharsets.UTF_8))) {
                exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
                send(exchange, 401, Map.of("ok", false, "error", "Unauthorized"));
                return;
            }

            String path = exchange.getRequestURI().getRawPath();
            String method = switch (path) {
                case "/api/status", "/api/players/online" -> "GET";
                case EXP_PATH -> "POST";
                default -> null;
            };
            if (method == null) {
                send(exchange, 404, Map.of("ok", false, "error", "Endpoint not found"));
                return;
            }
            if (!method.equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", method);
                send(exchange, 405, Map.of("ok", false, "error", "Only " + method + " is supported"));
                return;
            }
            if (EXP_PATH.equals(path)) {
                updateExp(exchange);
                return;
            }

            var players = onlinePlayers(clients);
            Object data = "/api/status".equals(path) ? status(clients, players.size()) : players;
            send(exchange, 200, Map.of("ok", true, "data", data));
        }
    }

    private static void updateExp(HttpExchange exchange) throws IOException {
        byte[] body = exchange.getRequestBody().readNBytes(MAX_EXP_BODY_BYTES + 1);
        if (body.length > MAX_EXP_BODY_BYTES) {
            send(exchange, 413, Map.of("ok", false, "error", "Dữ liệu yêu cầu quá lớn"));
            return;
        }

        int rate;
        try {
            rate = readExpRate(body);
        } catch (IOException | IllegalArgumentException e) {
            send(exchange, 400, Map.of("ok", false, "error", "rate phải là số nguyên từ 1 đến 127"));
            return;
        }

        try {
            Manager.gI().saveExpRate(rate);
        } catch (IOException e) {
            Log.error(AdminReadApi.class, e, "Could not save server EXP rate");
            send(exchange, 500, Map.of("ok", false, "error", "Không lưu được hệ số EXP"));
            return;
        }
        send(exchange, 200, Map.of("ok", true, "data", Map.of(
                "exp_rate", rate, "message", "Đã cập nhật hệ số EXP")));
    }

    private static int readExpRate(byte[] body) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(new String(body, StandardCharsets.UTF_8)))) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                throw new IllegalArgumentException();
            }
            reader.beginObject();
            if (!reader.hasNext() || !"rate".equals(reader.nextName()) || reader.peek() != JsonToken.NUMBER) {
                throw new IllegalArgumentException();
            }
            String value = reader.nextString();
            if (!value.matches("[1-9][0-9]{0,2}") || reader.hasNext()) {
                throw new IllegalArgumentException();
            }
            reader.endObject();
            int rate = Integer.parseInt(value);
            if (rate > Byte.MAX_VALUE || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException();
            }
            return rate;
        }
    }

    private static List<Map<String, Object>> onlinePlayers(Client clients) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Player player : clients.getPlayers()) {
            NPoint points = player.nPoint;
            Zone zone = player.zone;
            nro.models.map.Map map = zone == null ? null : zone.map;
            String name = player.name;
            if (name != null && points != null) {
                result.add(Map.of(
                        "id", player.id,
                        "name", name,
                        "gender", player.gender,
                        "power", points.power,
                        "map_id", map == null ? -1 : map.mapId));
            }
        }
        return result;
    }

    private static Map<String, Object> status(Client clients, int onlinePlayers) {
        Runtime runtime = Runtime.getRuntime();
        long memoryUsed = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024);
        return Map.ofEntries(
                Map.entry("server_name", ServerManager.NAME),
                Map.entry("game_port", ServerManager.PORT),
                Map.entry("database", DBService.DB_NAME),
                Map.entry("players_online", onlinePlayers),
                Map.entry("sessions", clients.getSessionCount()),
                Map.entry("exp_rate", Manager.RATE_EXP_SERVER),
                Map.entry("event_id", Manager.EVENT_SEVER),
                Map.entry("pending_event_id", Manager.EVENT_SEVER),
                Map.entry("memory_used_mb", memoryUsed),
                Map.entry("maintenance", Maintenance.isRuning),
                Map.entry("capabilities", List.of("exp.set")),
                Map.entry("write_enabled", false));
    }

    private static void send(HttpExchange exchange, int code, Object message) throws IOException {
        byte[] body = JSON.toJson(message).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(code, body.length);
        exchange.getResponseBody().write(body);
    }
}
