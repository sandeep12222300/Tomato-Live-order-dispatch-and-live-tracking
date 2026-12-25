package com.tomatolive.payment;

import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.payment.infrastructure.webhook.HmacWebhookSignatureVerifier;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacWebhookSignatureVerifierTest {

    private static final String SECRET = "whsec_aiopen_r2_test";
    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");
    private static final byte[] BODY = "{\"id\":\"evt_101\",\"type\":\"payment.succeeded\"}"
            .getBytes(StandardCharsets.UTF_8);

    private final HmacWebhookSignatureVerifier verifier =
            new HmacWebhookSignatureVerifier(SECRET, 300L, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void acceptsValidFreshSignature() {
        String header = verifier.sign(NOW.getEpochSecond(), BODY);
        assertThatCode(() -> verifier.verify(BODY, header)).doesNotThrowAnyException();
    }

    @Test
    void rejectsTamperedBodyOrWrongSecret() {
        String header = verifier.sign(NOW.getEpochSecond(), BODY);
        byte[] tampered = "{\"id\":\"evt_101\", \"type\":\"payment.succeeded\"}".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> verifier.verify(tampered, header))
                .isInstanceOf(UnauthorizedException.class);

        HmacWebhookSignatureVerifier other =
                new HmacWebhookSignatureVerifier("whsec_other", 300L, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> other.verify(BODY, header))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsStaleAndFutureTimestamps() {
        String stale = verifier.sign(NOW.minusSeconds(301).getEpochSecond(), BODY);
        String future = verifier.sign(NOW.plusSeconds(301).getEpochSecond(), BODY);

        assertThatThrownBy(() -> verifier.verify(BODY, stale))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> verifier.verify(BODY, future))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        assertThatThrownBy(() -> verifier.verify(BODY, null))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> verifier.verify(BODY, "v1=deadbeef"))
                .isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> verifier.verify(BODY, "t=notanumber,v1=deadbeef"))
                .isInstanceOf(UnauthorizedException.class);
    }
}
