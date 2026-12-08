package web;

import app.AppConfig;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import database.DatabaseManager;
import database.GestureHistory;
import device.ESP32Client;
import device.LEDPattern;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.imgcodecs.Imgcodecs;
import recognition.GestureEvent;
import recognition.GestureProcessor;
import recognition.GestureRecognizer;
import recognition.GestureType;

public class GestureVerseWebServer implements AutoCloseable {

    private static final int MAX_FRAME_BYTES = 2 * 1024 * 1024;
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    static {
    	    System.loadLibrary(Core.NATIVE_LIBRARY_NAME);
    	
        
    }

    private final GestureRecognizer recognizer = new GestureRecognizer();
    private final GestureProcessor processor = new GestureProcessor();
    private final DatabaseManager databaseManager = new DatabaseManager();
    private final ESP32Client esp32Client = new ESP32Client();

    private final Object recognitionLock = new Object();
    private final Object dbLock = new Object();
    private final Object espLock = new Object();

    private HttpServer server;
    private volatile boolean modelsLoaded = false;
    private volatile boolean running = false;
    private volatile boolean handDetected = false;
    private volatile String currentGesture = "Waiting...";
    private volatile float currentConfidence = 0.0f;
    private volatile LEDPattern currentPattern = new LEDPattern(0);

    public static void main(String[] args) throws Exception {
        GestureVerseWebServer webServer = new GestureVerseWebServer();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                webServer.close();
            } catch (Exception ignored) {
            }
        }));
        webServer.start(AppConfig.SERVER_PORT);
        Thread.currentThread().join();
    }

    public void start(int port) throws IOException {
        loadModelsSafely();
        connectDatabaseSafely();
        connectEsp32Safely();

        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/", this::handleIndex);
        server.createContext("/api/status", requireApiToken(this::handleStatus));
        server.createContext("/api/start", requireApiToken(this::handleStart));
        server.createContext("/api/stop", requireApiToken(this::handleStop));
        server.createContext("/api/recognize", requireApiToken(this::handleRecognize));
        server.createContext("/api/history", requireApiToken(this::handleHistory));
        server.createContext("/api/esp32/reconnect", requireApiToken(this::handleEspReconnect));

        server.start();
        System.out.println(
                "GestureVerse Web Dashboard running at http://localhost:" + port);
    }

    private void loadModelsSafely() {
        try {
            recognizer.loadModel();
            modelsLoaded = true;
        } catch (Exception e) {
            modelsLoaded = false;
            System.out.println("AI model load failed: " + e.getMessage());
        }
    }

    private void connectDatabaseSafely() {
        synchronized (dbLock) {
            if (databaseManager.isConnected()) {
                return;
            }
            try {
                databaseManager.connect();
            } catch (Exception e) {
                System.out.println("Database unavailable: " + e.getMessage());
            }
        }
    }

    private void connectEsp32Safely() {
        synchronized (espLock) {
            if (esp32Client.isConnected()) {
                return;
            }
            try {
                esp32Client.connect();
            } catch (Exception e) {
                System.out.println("ESP32 unavailable: " + e.getMessage());
            }
        }
    }

    private void handleIndex(HttpExchange exchange) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method Not Allowed");
            return;
        }

        String path = exchange.getRequestURI().getPath();
        if (!"/".equals(path) && !"/index.html".equals(path)) {
            sendText(exchange, 404, "Not Found");
            return;
        }

        Path htmlPath = Path.of("web", "index.html");
        if (!Files.exists(htmlPath)) {
            sendText(exchange, 500, "Missing web/index.html");
            return;
        }

        byte[] body = Files.readAllBytes(htmlPath);
        exchange.getResponseHeaders().set(
                "Content-Type", "text/html; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
        }
    }

    private void handleStatus(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) {
            return;
        }
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
            return;
        }
        sendJson(exchange, 200, buildStatusJson(false));
    }

    private void handleStart(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) {
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
            return;
        }

        synchronized (recognitionLock) {
            if (!modelsLoaded) {
                loadModelsSafely();
            }
            processor.reset();
            running = true;
            handDetected = false;
            currentGesture = "Waiting...";
            currentConfidence = 0.0f;
            currentPattern = new LEDPattern(0);
        }
        connectDatabaseSafely();
        connectEsp32Safely();

        sendJson(exchange, 200, buildStatusJson(false));
    }

    private void handleStop(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) {
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
            return;
        }

        synchronized (recognitionLock) {
            running = false;
            processor.reset();
            handDetected = false;
            currentGesture = "Waiting...";
            currentConfidence = 0.0f;
            currentPattern = new LEDPattern(0);
        }

        synchronized (espLock) {
            if (esp32Client.isConnected()) {
                try {
                    esp32Client.turnOffAll();
                } catch (Exception e) {
                    System.out.println("Unable to turn off LEDs: " + e.getMessage());
                }
            }
        }

        sendJson(exchange, 200, buildStatusJson(false));
    }

    private void handleEspReconnect(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) {
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
            return;
        }

        synchronized (espLock) {
            try {
                esp32Client.connect();
            } catch (Exception e) {
                System.out.println("ESP32 reconnect failed: " + e.getMessage());
            }
        }

        sendJson(exchange, 200, buildStatusJson(false));
    }

    private void handleRecognize(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) {
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
            return;
        }

        if (!modelsLoaded) {
            sendJson(exchange, 503, "{\"error\":\"AI models not loaded\"}");
            return;
        }

        byte[] imageBytes = readRequestBytes(exchange.getRequestBody(), MAX_FRAME_BYTES);
        if (imageBytes == null || imageBytes.length == 0) {
            sendJson(exchange, 400, "{\"error\":\"Empty image payload\"}");
            return;
        }

        MatOfByte encoded = new MatOfByte(imageBytes);
        Mat frame = null;
        boolean stabilized = false;

        try {
            frame = Imgcodecs.imdecode(encoded, Imgcodecs.IMREAD_COLOR);
            if (frame == null || frame.empty()) {
                sendJson(exchange, 400, "{\"error\":\"Invalid image frame\"}");
                return;
            }

            GestureEvent stableEvent = null;
            synchronized (recognitionLock) {
                if (!running) {
                    running = true;
                }

                GestureRecognizer.RecognitionResult result =
                        recognizer.recognize(frame);
                GestureType rawGesture = result.gesture();
                float confidence = result.confidence();

                handDetected = result.landmarks() != null;
                if (!handDetected) {
                    currentGesture = "No hand detected";
                    currentConfidence = 0.0f;
                } else if (rawGesture == GestureType.UNKNOWN) {
                    currentGesture = "Unknown";
                    currentConfidence = confidence;
                } else {
                    currentGesture = rawGesture.getDisplayName();
                    currentConfidence = confidence;
                }

                stableEvent = processor.process(rawGesture, confidence);
                if (stableEvent != null) {
                    stabilized = true;
                    currentPattern = mapGestureToLEDPattern(
                            stableEvent.getGesture());
                }
            }

            if (stableEvent != null) {
                LEDPattern pattern = currentPattern;
                synchronized (espLock) {
                    if (esp32Client.isConnected()) {
                        try {
                            esp32Client.setLEDPattern(pattern);
                        } catch (Exception e) {
                            System.out.println("ESP32 update failed: " + e.getMessage());
                        }
                    }
                }
                synchronized (dbLock) {
                    if (databaseManager.isConnected()) {
                        databaseManager.saveGesture(stableEvent);
                    }
                }
            }

            sendJson(exchange, 200, buildStatusJson(stabilized));
        } finally {
            if (frame != null) {
                frame.release();
            }
            encoded.release();
        }
    }

    private void handleHistory(HttpExchange exchange) throws IOException {
        if (handleCorsPreflight(exchange)) {
            return;
        }
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
            return;
        }

        List<GestureHistory> rows;
        synchronized (dbLock) {
            rows = databaseManager.getRecentHistory(25);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("{\"dbConnected\":").append(databaseManager.isConnected());
        sb.append(",\"items\":[");
        for (int i = 0; i < rows.size(); i++) {
            GestureHistory item = rows.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"id\":").append(item.getId())
              .append(",\"gesture\":\"").append(escapeJson(item.getGesture())).append('"')
              .append(",\"confidence\":").append(String.format(Locale.US, "%.4f", item.getConfidence()))
              .append(",\"detectedAt\":\"").append(escapeJson(TIME_FMT.format(item.getDetectedAt()))).append('"')
              .append('}');
        }
        sb.append("]}");

        sendJson(exchange, 200, sb.toString());
    }

    private String buildStatusJson(boolean stabilized) {
        boolean espOk = esp32Client.isConnected();
        boolean dbOk = databaseManager.isConnected();
        LEDPattern pat = currentPattern;

        return String.format(
                Locale.US,
                "{\"running\":%b,\"modelsLoaded\":%b,\"handDetected\":%b,"
                        + "\"gesture\":\"%s\",\"confidence\":%.4f,"
                        + "\"stabilized\":%b,\"espConnected\":%b,"
                        + "\"espUrl\":\"%s\",\"dbConnected\":%b,"
                        + "\"ledPattern\":%d,\"ledBinary\":\"%s\","
                        + "\"leds\":[%b,%b,%b,%b]}",
                running,
                modelsLoaded,
                handDetected,
                escapeJson(currentGesture),
                currentConfidence,
                stabilized,
                espOk,
                escapeJson(AppConfig.ESP32_URL),
                dbOk,
                pat.getPattern(),
                pat.toBinaryString(),
                pat.isLedOn(1),
                pat.isLedOn(2),
                pat.isLedOn(3),
                pat.isLedOn(4)
        );
    }

    private static LEDPattern mapGestureToLEDPattern(GestureType gesture) {
        return switch (gesture) {
            case OPEN_PALM -> new LEDPattern(15);
            case THUMBS_DOWN -> new LEDPattern(0);
            case ONE_FINGER -> new LEDPattern(8);
            case TWO_FINGERS -> new LEDPattern(12);
            case THREE_FINGERS -> new LEDPattern(14);
            case THUMBS_UP -> new LEDPattern(5);
            case UNKNOWN -> new LEDPattern(0);
        };
    }
    private static HttpHandler requireApiToken(HttpHandler next) {
        return exchange -> {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                handleCorsPreflight(exchange);
                return;
            }

            String expected = System.getenv("GESTUREVERSE_API_TOKEN");
            String auth = exchange.getRequestHeaders().getFirst("Authorization");

            String supplied = auth != null && auth.startsWith("Bearer ")
                    ? auth.substring(7) : "";

            boolean valid = expected != null && !expected.isBlank()
                    && java.security.MessageDigest.isEqual(
                            expected.getBytes(StandardCharsets.UTF_8),
                            supplied.getBytes(StandardCharsets.UTF_8));

            if (!valid) {
                sendJson(exchange, 401, "{\"error\":\"Unauthorized\"}");
                return;
            }

            next.handle(exchange);
        };
    }
    private static boolean handleCorsPreflight(HttpExchange exchange)
            throws IOException {
        if (!"OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            return false;
        }
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Origin",
                "https://vinodhiniloganathan02.github.io");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set(
        		"Access-Control-Allow-Headers", "Content-Type, Authorization");
        exchange.sendResponseHeaders(204, -1);
        exchange.close();
        return true;
    }

    private static byte[] readRequestBytes(InputStream is, int maxBytes) throws IOException {
        byte[] all = is.readNBytes(maxBytes + 1);
        if (all.length > maxBytes) {
            return null;
        }
        return all;
    }

    private static void sendJson(HttpExchange exchange, int status, String json)
            throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                "Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Origin",
                "https://vinodhiniloganathan02.github.io");
        exchange.getResponseHeaders().set(
                "Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set(
        		"Access-Control-Allow-Headers", "Content-Type, Authorization");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static void sendText(HttpExchange exchange, int status, String text)
            throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                "Content-Type", "text/plain; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    @Override
    public void close() throws Exception {
        if (server != null) {
            server.stop(0);
        }
        synchronized (espLock) {
            try {
                esp32Client.disconnect();
            } catch (Exception ignored) {
            }
        }
        synchronized (dbLock) {
            databaseManager.disconnect();
        }
        recognizer.close();
    }
}
