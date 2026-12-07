 
package database;

import app.AppConfig;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import recognition.GestureEvent;

public class DatabaseManager {

    private Connection connection;

    public void connect() {
        try {
            connection = DriverManager.getConnection(
                    AppConfig.DB_URL,
                    AppConfig.DB_USER,
                    AppConfig.DB_PASSWORD
            );

            System.out.println("Database Connected Successfully");

            createTable();

        } catch (SQLException e) {
            throw new RuntimeException(
                    "Database connection failed", e);
        }
    }

    private void createTable() throws SQLException {

        String sql = """
                CREATE TABLE IF NOT EXISTS gesture_history (
                    id INT AUTO_INCREMENT PRIMARY KEY,
                    gesture VARCHAR(50),
                    confidence FLOAT,
                    detected_at DATETIME
                )
                """;

        try (PreparedStatement statement =
                connection.prepareStatement(sql)) {

            statement.executeUpdate();
        }
    }

    public void saveGesture(GestureEvent event) {

        String sql = """
                INSERT INTO gesture_history
                (gesture, confidence, detected_at)
                VALUES (?, ?, ?)
                """;

        try (PreparedStatement statement =
                connection.prepareStatement(sql)) {

            statement.setString(
                    1, event.getGesture().getDisplayName());

            statement.setFloat(
                    2, event.getConfidence());

            statement.setTimestamp(
                    3, java.sql.Timestamp.valueOf(
                            event.getTimestamp()));

            statement.executeUpdate();

        } catch (SQLException e) {
            System.out.println(
                    "Unable to save gesture: " + e.getMessage());
        }
    }

    public boolean isConnected() {
        try {
            return connection != null && !connection.isClosed();
        } catch (SQLException e) {
            return false;
        }
    }

    public List<GestureHistory> getRecentHistory(int limit) {
        List<GestureHistory> history = new ArrayList<>();
        if (!isConnected()) {
            return history;
        }

        String sql = """
                SELECT id, gesture, confidence, detected_at
                FROM gesture_history
                ORDER BY id DESC
                LIMIT ?
                """;

        try (PreparedStatement statement =
                connection.prepareStatement(sql)) {
            statement.setInt(1, Math.max(1, Math.min(limit, 100)));

            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("id");
                    String gesture = rs.getString("gesture");
                    float confidence = rs.getFloat("confidence");
                    Timestamp ts = rs.getTimestamp("detected_at");
                    LocalDateTime detectedAt = ts != null
                            ? ts.toLocalDateTime()
                            : LocalDateTime.now();
                    history.add(new GestureHistory(
                            id, gesture, confidence, detectedAt));
                }
            }
        } catch (SQLException e) {
            System.out.println(
                    "Unable to load gesture history: " + e.getMessage());
        }

        return history;
    }

    public void disconnect() {
        try {
            if (connection != null) {
                connection.close();
                System.out.println("Database Disconnected");
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
}
