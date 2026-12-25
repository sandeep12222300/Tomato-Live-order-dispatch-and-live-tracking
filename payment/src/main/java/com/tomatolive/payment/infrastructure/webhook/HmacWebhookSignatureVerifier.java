package com.tomatolive.payment.infrastructure.webhook;

import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.payment.application.port.WebhookVerifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Verifies {@code X-Signature: t=<unix_seconds>,v1=<hex_hmac>} headers using HMAC-SHA256
 * over the exact raw HTTP body bytes, timestamp tolerance validation, and constant-time comparison.
 */
@Component
public class HmacWebhookSignatureVerifier implements WebhookVerifier {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private final byte[] secretBytes;
    private final long toleranceSeconds;
    private final Clock clock;

    @Autowired
    public HmacWebhookSignatureVerifier(
            @Value("${tomatolive.payment.webhook.secret}") String secret,
            @Value("${tomatolive.payment.webhook.tolerance-seconds:300}") long toleranceSeconds) {
        this(secret, toleranceSeconds, Clock.systemUTC());
    }

    public HmacWebhookSignatureVerifier(String secret, long toleranceSeconds, Clock clock) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("WEBHOOK_SECRET must not be blank");
        }
        if (toleranceSeconds <= 0) {
            throw new IllegalArgumentException("Webhook timestamp tolerance must be positive");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.toleranceSeconds = toleranceSeconds;
        this.clock = clock;
    }

    @Override
    public void verify(byte[] rawBody, String signatureHeader) {
        if (rawBody == null) {
            throw new UnauthorizedException("Missing webhook payload");
        }
        ParsedSignature parsed = parseHeader(signatureHeader);
        long nowSeconds = clock.instant().getEpochSecond();
        long ageSeconds = Math.abs(nowSeconds - parsed.timestamp());
        if (ageSeconds > toleranceSeconds) {
            throw new UnauthorizedException("Webhook signature timestamp is outside the allowed tolerance window");
        }

        byte[] expectedMac = computeHmac(parsed.timestampRaw(), rawBody);
        boolean matched = false;
        for (byte[] candidate : parsed.signatures()) {
            if (MessageDigest.isEqual(expectedMac, candidate)) {
                matched = true;
            }
        }
        if (!matched) {
            throw new UnauthorizedException("Invalid webhook signature");
        }
    }

    public String sign(long unixTimestampSeconds, byte[] rawBody) {
        String timestampRaw = Long.toString(unixTimestampSeconds);
        byte[] mac = computeHmac(timestampRaw, rawBody);
        return "t=" + timestampRaw + ",v1=" + HEX_FORMAT.formatHex(mac);
    }

    private byte[] computeHmac(String timestampRaw, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALGORITHM));
            mac.update(timestampRaw.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '.');
            mac.update(rawBody);
            return mac.doFinal();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    private static ParsedSignature parseHeader(String header) {
        if (header == null || header.isBlank()) {
            throw new UnauthorizedException("Missing X-Signature header");
        }
        String timestampRaw = null;
        long timestamp = 0L;
        List<byte[]> signatures = new ArrayList<>();

        for (String part : header.split(",")) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq <= 0 || eq == trimmed.length() - 1) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            String value = trimmed.substring(eq + 1).trim();
            if ("t".equals(key)) {
                if (timestampRaw != null) {
                    throw new UnauthorizedException("Duplicate timestamp in X-Signature header");
                }
                try {
                    timestampRaw = value;
                    timestamp = Long.parseLong(value);
                } catch (NumberFormatException ex) {
                    throw new UnauthorizedException("Invalid timestamp in X-Signature header");
                }
            } else if ("v1".equals(key)) {
                try {
                    signatures.add(HEX_FORMAT.parseHex(value));
                } catch (IllegalArgumentException ex) {
                    throw new UnauthorizedException("Invalid hex signature in X-Signature header");
                }
            }
        }

        if (timestampRaw == null || signatures.isEmpty()) {
            throw new UnauthorizedException("Malformed X-Signature header");
        }
        return new ParsedSignature(timestampRaw, timestamp, signatures);
    }

    private record ParsedSignature(String timestampRaw, long timestamp, List<byte[]> signatures) {
    }
}
