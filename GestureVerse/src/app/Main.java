 
package app;

import javafx.application.Application;
import ui.GestureVerseUI;
import web.GestureVerseServer;

public class Main {

    public static void main(String[] args) {

        System.out.println("Starting GestureVerse...");

        try {
            GestureVerseServer.start();
            System.out.println("Web Server Started!");
        } catch (Exception e) {
            System.out.println("Web Server Error: " + e.getMessage());
        }

        Application.launch(GestureVerseUI.class, args);
    }
}
