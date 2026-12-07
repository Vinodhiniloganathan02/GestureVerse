 
package web;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class GestureVerseServer {

    private static HttpServer server;

    private static volatile String currentGesture = "Waiting...";
    private static volatile String cameraStatus = "Not Started";
    private static volatile String espStatus = "Disconnected";
    private static volatile String dbStatus = "Disconnected";
    private static volatile float confidence = 0.0f;

    public static void start() throws IOException {

        if (server != null) {
            return;
        }

        server = HttpServer.create(
                new InetSocketAddress("0.0.0.0", 8080), 0);

        // Main dashboard
        server.createContext("/", exchange -> {

            String html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport"
                          content="width=device-width, initial-scale=1.0">

                    <title>GestureVerse Dashboard</title>

                    <style>
                        body {
                            font-family: Arial, sans-serif;
                            background: #f2f4f8;
                            margin: 0;
                            padding: 30px;
                            color: #222;
                        }

                        .container {
                            max-width: 850px;
                            margin: auto;
                        }

                        h1 {
                            color: #263c70;
                            text-align: center;
                            font-size: 36px;
                        }

                        .subtitle {
                            text-align: center;
                            color: #666;
                        }

                        .card {
                            background: white;
                            padding: 25px;
                            margin-top: 20px;
                            border-radius: 14px;
                            box-shadow: 0 3px 12px
                                        rgba(0,0,0,0.08);
                        }

                        .gesture {
                            font-size: 30px;
                            font-weight: bold;
                            color: #263c70;
                            text-align: center;
                        }

                        .confidence {
                            text-align: center;
                            font-size: 19px;
                        }

                        .status {
                            display: flex;
                            justify-content: space-between;
                            padding: 13px;
                            border-bottom: 1px solid #eee;
                        }

                        .value {
                            font-weight: bold;
                        }

                        .footer {
                            text-align: center;
                            color: #888;
                            margin-top: 25px;
                        }
                    </style>
                </head>

                <body>

                    <div class="container">

                        <h1>GestureVerse</h1>

                        <p class="subtitle">
                            AI-Based Hand Gesture Recognition
                            and IoT Control System
                        </p>

                        <div class="card">

                            <h2>Gesture Recognition</h2>

                            <p class="gesture" id="gesture">
                                Waiting...
                            </p>

                            <p class="confidence" id="confidence">
                                Confidence: 0%
                            </p>

                        </div>

                        <div class="card">

                            <h2>System Status</h2>

                            <div class="status">
                                <span>Camera</span>
                                <span class="value"
                                      id="camera">Not Started</span>
                            </div>

                            <div class="status">
                                <span>ESP32</span>
                                <span class="value"
                                      id="esp32">Disconnected</span>
                            </div>

                            <div class="status">
                                <span>MySQL Database</span>
                                <span class="value"
                                      id="database">Disconnected</span>
                            </div>

                        </div>

                        <p class="footer">
                            GestureVerse | Java | AI | IoT
                        </p>

                    </div>

                    <script>

                        async function updateDashboard() {

                            try {

                                const response =
                                    await fetch('/api/status');

                                const data = await response.json();

                                document.getElementById('gesture')
                                    .textContent = data.gesture;

                                document.getElementById('confidence')
                                    .textContent =
                                    'Confidence: ' +
                                    data.confidence + '%';

                                document.getElementById('camera')
                                    .textContent = data.camera;

                                document.getElementById('esp32')
                                    .textContent = data.esp32;

                                document.getElementById('database')
                                    .textContent = data.database;

                            } catch (error) {

                                console.log(
                                    'Unable to fetch system status');

                            }
                        }

                        updateDashboard();

                        setInterval(updateDashboard, 1000);

                    </script>

                </body>
                </html>
                """;

            sendResponse(exchange, html, "text/html; charset=UTF-8");
        });

        // Live status API
        server.createContext("/api/status", exchange -> {

            String json = String.format(
                    java.util.Locale.US,
                    """
                    {
                        "gesture": "%s",
                        "camera": "%s",
                        "esp32": "%s",
                        "database": "%s",
                        "confidence": %.2f
                    }
                    """,
                    escapeJson(currentGesture),
                    escapeJson(cameraStatus),
                    escapeJson(espStatus),
                    escapeJson(dbStatus),
                    confidence * 100
            );

            sendResponse(
                    exchange,
                    json,
                    "application/json; charset=UTF-8");
        });

        server.start();

        System.out.println("GestureVerse Web Server Started!");
        System.out.println("Open: http://localhost:8080");
    }

    private static void sendResponse(
            HttpExchange exchange,
            String response,
            String contentType) throws IOException {

        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);

        exchange.getResponseHeaders().set(
                "Content-Type", contentType);

        exchange.sendResponseHeaders(200, bytes.length);

        try (var output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    private static String escapeJson(String value) {

        if (value == null) {
            return "";
        }

        return value.replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r");
    }

    // Methods used by GestureVerseUI to update the dashboard

    public static void updateGesture(
            String gesture, float value) {

        currentGesture = gesture;
        confidence = value;
    }

    public static void updateCameraStatus(String status) {
        cameraStatus = status;
    }

    public static void updateESPStatus(String status) {
        espStatus = status;
    }

    public static void updateDatabaseStatus(String status) {
        dbStatus = status;
    }

    public static void stop() {

        if (server != null) {
            server.stop(0);
            server = null;
        }
    }
}
