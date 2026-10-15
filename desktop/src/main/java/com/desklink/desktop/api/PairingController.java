package com.desklink.desktop.api;

import com.desklink.desktop.pairing.PairingService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

@RestController
@RequestMapping("/api/v1/pairing/requests")
public class PairingController {

    public record CreateRequest(String deviceName, String code) {}

    public record CreatedResponse(String pairingId, String pollSecret, long approvalTimeoutSeconds) {}

    public record PollResponse(String status, String deviceId, String deviceSecret) {}

    public record ErrorResponse(String error) {}

    private final PairingService pairing;

    public PairingController(PairingService pairing) {
        this.pairing = pairing;
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody CreateRequest body) {
        try {
            PairingService.Created created = pairing.submit(body.deviceName(), body.code());
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(new CreatedResponse(
                    created.pairingId(), created.pollSecret(), created.approvalTimeoutSeconds()));
        } catch (PairingService.PairingException e) {
            return switch (e.failure()) {
                case BAD_REQUEST -> error(HttpStatus.BAD_REQUEST, "bad_request");
                case INVALID_CODE -> error(HttpStatus.FORBIDDEN, "invalid_code");
                case LOCKED_OUT -> error(HttpStatus.TOO_MANY_REQUESTS, "too_many_attempts");
            };
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> poll(
            @PathVariable("id") String id,
            @RequestHeader(value = "X-Pairing-Secret", required = false) String secret) {
        Optional<PairingService.PollResult> result = pairing.poll(id, secret);
        if (result.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "not_found");
        }
        PairingService.PollResult r = result.get();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new PollResponse(r.status().name(), r.deviceId(), r.deviceSecret()));
    }

    private static ResponseEntity<ErrorResponse> error(HttpStatus status, String code) {
        return ResponseEntity.status(status).body(new ErrorResponse(code));
    }
}