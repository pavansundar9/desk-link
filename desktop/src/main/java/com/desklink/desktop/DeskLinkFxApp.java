package com.desklink.desktop;

import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;

public class DeskLinkFxApp extends Application {

    private ConfigurableApplicationContext context;

    @Override
    public void init() {
        context = new SpringApplicationBuilder(DeskLinkApplication.class)
                .run(getParameters().getRaw().toArray(new String[0]));
    }

    @Override
    public void start(Stage stage) {
        String port = context.getEnvironment().getProperty("server.port", "8765");
        List<String> addresses = NetworkInfo.lanAddresses();

        VBox root = new VBox(10);
        root.setPadding(new Insets(20));
        root.getChildren().add(new Label("DeskLink server is running"));
        if (addresses.isEmpty()) {
            root.getChildren().add(new Label("No LAN address found. Check your Wi-Fi connection."));
        } else {
            for (String ip : addresses) {
                root.getChildren().add(new Label("http://" + ip + ":" + port));
            }
        }
        root.getChildren().add(new Label("INSECURE: plain HTTP, development only"));

        stage.setTitle("DeskLink");
        stage.setScene(new Scene(root, 420, 200));
        stage.show();
    }

    @Override
    public void stop() {
        if (context != null) {
            context.close();
        }
    }
}