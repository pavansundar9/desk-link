package com.desklink.desktop.pairing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Pairing rules: short-lived single-use code, explicit approval, one-time credential delivery. */
@Service
public class PairingService {

    private static final Logger log = LoggerFactory.getLogger(PairingService.class);

    public static final Duration CODE_TTL = Duration.ofMinutes(2);
    public static final Duration APPROVAL_TTL = Duration.ofSeconds(60);
    private static final Duration KEEP_AFTER_DECISION = Duration.ofMinutes(5);
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int MAX_NAME_LENGTH = 64;

    public enum Status { PENDING, APPROVED, DENIED, EXPIRED }

    public enum Failure { INVALID_CODE, LOCKED_OUT, BAD_REQUEST }

    public static class PairingException extends RuntimeException {
        private final Failure failure;

        public PairingException(Failure failure) {
            super(failure.name());
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }

    public record CodeInfo(String code, Instant expiresAt) {}

    public record PendingRequestView(String id, String deviceName, Instant expiresAt) {}

    public record Created(String pairingId, String pollSecret, long approvalTimeoutSeconds) {}

    public record PollResult(Status status, String deviceId, String deviceSecret) {}

    private static final class ActiveCode {
        final String code;
        final Instant expiresAt;
        int failedAttempts;

        ActiveCode(String code, Instant expiresAt) {
            this.code = code;
            this.expiresAt = expiresAt;
        }
    }

    private static final class Request {
        final String id;
        final String pollSecret;
        final String deviceName;
        final Instant expiresAt;
        Status status = Status.PENDING;
        String deviceId;
        String deviceSecret;
        Instant removeAfter;

        Request(String id, String pollSecret, String deviceName, Instant expiresAt) {
            this.id = id;
            this.pollSecret = pollSecret;
            this.deviceName = deviceName;
            this.expiresAt = expiresAt;
        }
    }

    private final DeviceStore store;
    private final Clock clock;
    private final Map<String, Request> requests = new HashMap<>();
    private ActiveCode active;

    public PairingService(DeviceStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    // ---- pairing mode (used by the desktop UI) ----

    public synchronized CodeInfo startPairing() {
        active = new ActiveCode(Secrets.sixDigitCode(), clock.instant().plus(CODE_TTL));
        log.info("Pairing mode started");
        return new CodeInfo(active.code, active.expiresAt);
    }

    public synchronized void stopPairing() {
        active = null;
    }

    public synchronized Optional<CodeInfo> activeCode() {
        expireCode();
        return active == null
                ? Optional.empty()
                : Optional.of(new CodeInfo(active.code, active.expiresAt));
    }

    // ---- called by the REST controller ----

    public synchronized Created submit(String deviceName, String code) {
        purge();
        String name = cleanName(deviceName);
        if (code == null || !code.matches("\\d{6}")) {
            throw new PairingException(Failure.BAD_REQUEST);
        }
        expireCode();
        if (active == null) {
            throw new PairingException(Failure.INVALID_CODE);
        }
        if (!Secrets.constantTimeEquals(active.code, code)) {
            active.failedAttempts++;
            if (active.failedAttempts >= MAX_FAILED_ATTEMPTS) {
                active = null;
                log.warn("Pairing code invalidated after too many wrong attempts");
                throw new PairingException(Failure.LOCKED_OUT);
            }
            throw new PairingException(Failure.INVALID_CODE);
        }
        active = null; // single use

        Request request = new Request(UUID.randomUUID().toString(), Secrets.newToken(), name,
                clock.instant().plus(APPROVAL_TTL));
        requests.put(request.id, request);
        log.info("Pairing request received from '{}'", name);
        return new Created(request.id, request.pollSecret, APPROVAL_TTL.getSeconds());
    }

    /** Empty means unknown request or wrong poll secret (deliberately indistinguishable). */
    public synchronized Optional<PollResult> poll(String requestId, String pollSecret) {
        purge();
        Request request = requests.get(requestId);
        if (request == null || pollSecret == null
                || !Secrets.constantTimeEquals(request.pollSecret, pollSecret)) {
            return Optional.empty();
        }
        if (request.status == Status.APPROVED) {
            PollResult result = new PollResult(Status.APPROVED, request.deviceId, request.deviceSecret);
            requests.remove(requestId); // credentials are delivered only once
            return Optional.of(result);
        }
        return Optional.of(new PollResult(request.status, null, null));
    }

    // ---- called by the desktop UI ----

    public synchronized List<PendingRequestView> pendingRequests() {
        purge();
        List<PendingRequestView> out = new ArrayList<>();
        for (Request r : requests.values()) {
            if (r.status == Status.PENDING) {
                out.add(new PendingRequestView(r.id, r.deviceName, r.expiresAt));
            }
        }
        out.sort(Comparator.comparing(PendingRequestView::expiresAt));
        return out;
    }

    public synchronized boolean approve(String requestId) {
        purge();
        Request request = requests.get(requestId);
        if (request == null || request.status != Status.PENDING) {
            return false;
        }
        Instant now = clock.instant();
        String deviceId = UUID.randomUUID().toString();
        String secret = Secrets.newToken();
        store.add(new DeviceRecord(deviceId, request.deviceName, Secrets.sha256(secret), now));
        request.status = Status.APPROVED;
        request.deviceId = deviceId;
        request.deviceSecret = secret;
        request.removeAfter = now.plus(KEEP_AFTER_DECISION);
        log.info("Device approved: '{}' ({})", request.deviceName, deviceId);
        return true;
    }

    public synchronized boolean deny(String requestId) {
        purge();
        Request request = requests.get(requestId);
        if (request == null || request.status != Status.PENDING) {
            return false;
        }
        request.status = Status.DENIED;
        request.removeAfter = clock.instant().plus(KEEP_AFTER_DECISION);
        log.info("Pairing request denied: '{}'", request.deviceName);
        return true;
    }

    // ---- internals ----

    private void expireCode() {
        if (active != null && !clock.instant().isBefore(active.expiresAt)) {
            active = null;
        }
    }

    private void purge() {
        Instant now = clock.instant();
        Iterator<Request> it = requests.values().iterator();
        while (it.hasNext()) {
            Request r = it.next();
            if (r.status == Status.PENDING && !now.isBefore(r.expiresAt)) {
                r.status = Status.EXPIRED;
                r.removeAfter = now.plus(KEEP_AFTER_DECISION);
            }
            if (r.removeAfter != null && !now.isBefore(r.removeAfter)) {
                it.remove();
            }
        }
    }

    private static String cleanName(String raw) {
        if (raw == null) {
            throw new PairingException(Failure.BAD_REQUEST);
        }
        String name = raw.trim();
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new PairingException(Failure.BAD_REQUEST);
        }
        for (char c : name.toCharArray()) {
            if (Character.isISOControl(c)) {
                throw new PairingException(Failure.BAD_REQUEST);
            }
        }
        return name;
    }
}