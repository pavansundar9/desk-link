package com.desklink.desktop.pairing;

import java.time.Instant;

/** A paired phone. Only the hash of its secret is stored. */
public record DeviceRecord(String deviceId, String name, String secretHash, Instant pairedAt) {
}