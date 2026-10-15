package com.desklink.desktop.ui;

import com.desklink.desktop.pairing.DeviceRecord;
import com.desklink.desktop.pairing.DeviceStore;
import com.desklink.desktop.pairing.PairingService;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** Main desktop window: addresses, pairing code, approval prompts, paired devices. */
public class MainView {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("d MMM yyyy HH:mm").withZone(ZoneId.systemDefault());

    private final PairingService pairing;
    private final DeviceStore devices;
    private final ScrollPane root;
    private final Label codeLabel = new Label("------");
    private final Label codeStatus = new Label();
    private final VBox pendingBox = new VBox(6);
    private final VBox devicesBox = new VBox(6);
    private String pendingKey = null;
    private String devicesKey = null;

    public MainView(String port, List<String> addresses, PairingService pairing, DeviceStore devices) {
        this.pairing = pairing;
        this.devices = devices;

        Label title = new Label("DeskLink");
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");

        VBox addressBox = new VBox(2);
        if (addresses.isEmpty()) {
            addressBox.getChildren().add(new Label("No LAN address found. Check your Wi-Fi connection."));
        } else {
            addressBox.getChildren().add(new Label("Enter one of these on your phone:"));
            for (String ip : addresses) {
                addressBox.getChildren().add(new Label("   " + ip + ":" + port));
            }
        }
        Label insecure = new Label("INSECURE: plain HTTP, development only");
        insecure.setStyle("-fx-text-fill: #b00020;");

        codeLabel.setStyle("-fx-font-size: 36px; -fx-font-family: monospace;");
        Button start = new Button("Start pairing");
        start.setOnAction(e -> runAction(pairing::startPairing));
        Button stop = new Button("Stop pairing");
        stop.setOnAction(e -> runAction(pairing::stopPairing));

        VBox content = new VBox(12,
                title, addressBox, insecure,
                heading("Pairing code"), codeLabel, codeStatus, new HBox(8, start, stop),
                heading("Pairing requests (only approve phones you recognise)"), pendingBox,
                heading("Paired devices"), devicesBox);
        content.setPadding(new Insets(20));

        root = new ScrollPane(content);
        root.setFitToWidth(true);
    }

    public Parent getRoot() {
        return root;
    }

    /** Called once per second on the JavaFX thread. */
    public void refresh() {
        Optional<PairingService.CodeInfo> code = pairing.activeCode();
        if (code.isPresent()) {
            String c = code.get().code();
            codeLabel.setText(c.substring(0, 3) + " " + c.substring(3));
            long secs = Math.max(0, Duration.between(Instant.now(), code.get().expiresAt()).getSeconds());
            codeStatus.setText(String.format("Expires in %d:%02d", secs / 60, secs % 60));
        } else {
            codeLabel.setText("------");
            codeStatus.setText("Pairing is off. Click Start pairing.");
        }

        List<PairingService.PendingRequestView> pending = pairing.pendingRequests();
        String newPendingKey = pending.stream()
                .map(PairingService.PendingRequestView::id).collect(Collectors.joining(","));
        if (!newPendingKey.equals(pendingKey)) {
            pendingKey = newPendingKey;
            rebuildPending(pending);
        }

        List<DeviceRecord> paired = devices.list();
        String newDevicesKey = paired.stream()
                .map(DeviceRecord::deviceId).collect(Collectors.joining(","));
        if (!newDevicesKey.equals(devicesKey)) {
            devicesKey = newDevicesKey;
            rebuildDevices(paired);
        }
    }

    private void rebuildPending(List<PairingService.PendingRequestView> pending) {
        pendingBox.getChildren().clear();
        if (pending.isEmpty()) {
            pendingBox.getChildren().add(new Label("No pairing requests."));
            return;
        }
        for (PairingService.PendingRequestView r : pending) {
            Label text = new Label("\"" + r.deviceName() + "\" wants to pair");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Button approve = new Button("Approve");
            approve.setOnAction(e -> runAction(() -> pairing.approve(r.id())));
            Button deny = new Button("Deny");
            deny.setOnAction(e -> runAction(() -> pairing.deny(r.id())));
            pendingBox.getChildren().add(new HBox(8, text, spacer, approve, deny));
        }
    }

    private void rebuildDevices(List<DeviceRecord> paired) {
        devicesBox.getChildren().clear();
        if (paired.isEmpty()) {
            devicesBox.getChildren().add(new Label("No paired devices."));
            return;
        }
        for (DeviceRecord d : paired) {
            Label text = new Label(d.name() + "  (paired " + WHEN.format(d.pairedAt()) + ")");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Button revoke = new Button("Revoke");
            revoke.setOnAction(e -> confirmRevoke(d));
            devicesBox.getChildren().add(new HBox(8, text, spacer, revoke));
        }
    }

    private void confirmRevoke(DeviceRecord d) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "Revoke \"" + d.name() + "\"? It will have to pair again.",
                ButtonType.OK, ButtonType.CANCEL);
        alert.setHeaderText(null);
        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isPresent() && choice.get() == ButtonType.OK) {
            runAction(() -> devices.remove(d.deviceId()));
        }
    }

    private void runAction(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            new Alert(Alert.AlertType.ERROR, String.valueOf(ex.getMessage())).showAndWait();
        } finally {
            refresh();
        }
    }

    private static Label heading(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-weight: bold;");
        return label;
    }
}