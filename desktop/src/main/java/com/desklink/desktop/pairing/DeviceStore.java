package com.desklink.desktop.pairing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Persists paired devices in %APPDATA%\DeskLink\devices.properties (hashes only). */
@Component
public class DeviceStore {

    private static final Logger log = LoggerFactory.getLogger(DeviceStore.class);
    private static final String HASH_SUFFIX = ".hash";

    private final Path file;
    private final Map<String, DeviceRecord> devices = new LinkedHashMap<>();

    public DeviceStore(@Value("${desklink.data-dir:}") String dataDir) {
        Path dir;
        if (!dataDir.isBlank()) {
            dir = Path.of(dataDir);
        } else {
            String appData = System.getenv("APPDATA");
            dir = appData != null
                    ? Path.of(appData, "DeskLink")
                    : Path.of(System.getProperty("user.home"), ".desklink");
        }
        this.file = dir.resolve("devices.properties");
        load();
    }

    public synchronized List<DeviceRecord> list() {
        return new ArrayList<>(devices.values());
    }

    public synchronized void add(DeviceRecord device) {
        devices.put(device.deviceId(), device);
        try {
            save();
        } catch (IOException e) {
            devices.remove(device.deviceId());
            throw new IllegalStateException("Could not save device list: " + e.getMessage(), e);
        }
    }

    public synchronized boolean remove(String deviceId) {
        DeviceRecord old = devices.remove(deviceId);
        if (old == null) {
            return false;
        }
        try {
            save();
        } catch (IOException e) {
            devices.put(deviceId, old);
            throw new IllegalStateException("Could not save device list: " + e.getMessage(), e);
        }
        log.info("Device revoked: {} ({})", old.name(), deviceId);
        return true;
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            props.load(in);
        } catch (IOException e) {
            log.warn("Could not read device list, starting empty: {}", e.getMessage());
            return;
        }
        for (String key : props.stringPropertyNames()) {
            if (!key.endsWith(HASH_SUFFIX)) {
                continue;
            }
            String id = key.substring(0, key.length() - HASH_SUFFIX.length());
            String name = props.getProperty(id + ".name", "Unknown device");
            Instant pairedAt;
            try {
                pairedAt = Instant.parse(props.getProperty(id + ".pairedAt", ""));
            } catch (DateTimeParseException e) {
                pairedAt = Instant.EPOCH;
            }
            devices.put(id, new DeviceRecord(id, name, props.getProperty(key), pairedAt));
        }
        log.info("Loaded {} paired device(s)", devices.size());
    }

    private void save() throws IOException {
        Files.createDirectories(file.getParent());
        Properties props = new Properties();
        for (DeviceRecord d : devices.values()) {
            props.setProperty(d.deviceId() + ".name", d.name());
            props.setProperty(d.deviceId() + HASH_SUFFIX, d.secretHash());
            props.setProperty(d.deviceId() + ".pairedAt", d.pairedAt().toString());
        }
        Path tmp = file.resolveSibling("devices.properties.tmp");
        try (OutputStream out = Files.newOutputStream(tmp)) {
            props.store(out, "DeskLink paired devices (secret hashes only)");
        }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}