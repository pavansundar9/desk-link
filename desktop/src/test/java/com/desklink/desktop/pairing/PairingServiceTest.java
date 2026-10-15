package com.desklink.desktop.pairing;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PairingServiceTest {

    @TempDir
    Path tempDir;

    private MutableClock clock;
    private DeviceStore store;
    private PairingService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        store = new DeviceStore(tempDir.toString());
        service = new PairingService(store, clock);
    }

    @Test
    void validCodeCreatesPendingRequest() {
        String code = service.startPairing().code();
        PairingService.Created created = service.submit("Pixel 8", code);
        assertNotNull(created.pairingId());
        assertEquals(1, service.pendingRequests().size());
        assertEquals("Pixel 8", service.pendingRequests().get(0).deviceName());
    }

    @Test
    void wrongCodeIsRejected() {
        String code = service.startPairing().code();
        String bad = wrong(code);
        assertEquals(PairingService.Failure.INVALID_CODE,
                failureOf(() -> service.submit("Pixel 8", bad)));
    }

    @Test
    void noActiveCodeIsRejectedLikeAWrongCode() {
        assertEquals(PairingService.Failure.INVALID_CODE,
                failureOf(() -> service.submit("Pixel 8", "123456")));
    }

    @Test
    void expiredCodeIsRejected() {
        String code = service.startPairing().code();
        clock.advance(PairingService.CODE_TTL.plusSeconds(1));
        assertEquals(PairingService.Failure.INVALID_CODE,
                failureOf(() -> service.submit("Pixel 8", code)));
    }

    @Test
    void codeIsSingleUse() {
        String code = service.startPairing().code();
        service.submit("Pixel 8", code);
        assertEquals(PairingService.Failure.INVALID_CODE,
                failureOf(() -> service.submit("Other phone", code)));
    }

    @Test
    void fiveWrongAttemptsInvalidateTheCode() {
        String code = service.startPairing().code();
        String bad = wrong(code);
        for (int i = 0; i < 4; i++) {
            assertEquals(PairingService.Failure.INVALID_CODE,
                    failureOf(() -> service.submit("Pixel 8", bad)));
        }
        assertEquals(PairingService.Failure.LOCKED_OUT,
                failureOf(() -> service.submit("Pixel 8", bad)));
        assertEquals(PairingService.Failure.INVALID_CODE,
                failureOf(() -> service.submit("Pixel 8", code)));
    }

    @Test
    void badInputIsRejected() {
        String code = service.startPairing().code();
        assertEquals(PairingService.Failure.BAD_REQUEST, failureOf(() -> service.submit("  ", code)));
        assertEquals(PairingService.Failure.BAD_REQUEST, failureOf(() -> service.submit("Pixel 8", "12")));
        assertEquals(PairingService.Failure.BAD_REQUEST, failureOf(() -> service.submit(null, code)));
    }

    @Test
    void approvalDeliversCredentialsOnceAndStoresOnlyTheHash() {
        String code = service.startPairing().code();
        PairingService.Created created = service.submit("Pixel 8", code);

        assertEquals(PairingService.Status.PENDING,
                service.poll(created.pairingId(), created.pollSecret()).orElseThrow().status());
        assertTrue(service.approve(created.pairingId()));

        PairingService.PollResult first =
                service.poll(created.pairingId(), created.pollSecret()).orElseThrow();
        assertEquals(PairingService.Status.APPROVED, first.status());
        assertNotNull(first.deviceId());
        assertNotNull(first.deviceSecret());

        assertTrue(service.poll(created.pairingId(), created.pollSecret()).isEmpty());
        assertEquals(1, store.list().size());
        assertNotEquals(first.deviceSecret(), store.list().get(0).secretHash());
        assertEquals(Secrets.sha256(first.deviceSecret()), store.list().get(0).secretHash());
    }

    @Test
    void wrongPollSecretLooksLikeUnknownRequest() {
        String code = service.startPairing().code();
        PairingService.Created created = service.submit("Pixel 8", code);
        assertTrue(service.poll(created.pairingId(), "not-the-secret").isEmpty());
        assertTrue(service.poll("no-such-id", created.pollSecret()).isEmpty());
    }

    @Test
    void deniedRequestIsNotPaired() {
        String code = service.startPairing().code();
        PairingService.Created created = service.submit("Pixel 8", code);
        assertTrue(service.deny(created.pairingId()));
        assertEquals(PairingService.Status.DENIED,
                service.poll(created.pairingId(), created.pollSecret()).orElseThrow().status());
        assertEquals(0, store.list().size());
    }

    @Test
    void unapprovedRequestExpires() {
        String code = service.startPairing().code();
        PairingService.Created created = service.submit("Pixel 8", code);
        clock.advance(PairingService.APPROVAL_TTL.plusSeconds(1));
        assertTrue(service.pendingRequests().isEmpty());
        assertFalse(service.approve(created.pairingId()));
        assertEquals(PairingService.Status.EXPIRED,
                service.poll(created.pairingId(), created.pollSecret()).orElseThrow().status());
    }

    @Test
    void pairedDevicesSurviveARestartAndCanBeRevoked() {
        String code = service.startPairing().code();
        PairingService.Created created = service.submit("Pixel 8", code);
        service.approve(created.pairingId());

        DeviceStore reloaded = new DeviceStore(tempDir.toString());
        assertEquals(1, reloaded.list().size());
        assertEquals("Pixel 8", reloaded.list().get(0).name());

        assertTrue(reloaded.remove(reloaded.list().get(0).deviceId()));
        assertEquals(0, new DeviceStore(tempDir.toString()).list().size());
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    private static PairingService.Failure failureOf(Runnable action) {
        return assertThrows(PairingService.PairingException.class, action::run).failure();
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}