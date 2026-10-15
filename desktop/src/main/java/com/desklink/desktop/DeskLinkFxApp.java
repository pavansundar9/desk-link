package com.desklink.desktop;

import com.desklink.desktop.pairing.DeviceStore;
import com.desklink.desktop.pairing.PairingService;
import com.desklink.desktop.ui.MainView;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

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
        MainView view = new MainView(port, NetworkInfo.lanAddresses(),
                context.getBean(PairingService.class), context.getBean(DeviceStore.class));

        Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), e -> view.refresh()));
        ticker.setCycleCount(Animation.INDEFINITE);
        ticker.play();
        view.refresh();

        stage.setTitle("DeskLink");
        stage.setScene(new Scene(view.getRoot(), 560, 640));
        stage.show();
    }

    @Override
    public void stop() {
        if (context != null) {
            context.close();
        }
    }
}