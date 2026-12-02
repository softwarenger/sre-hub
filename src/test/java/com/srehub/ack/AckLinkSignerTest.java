package com.srehub.ack;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

class AckLinkSignerTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");

    private final AckLinkSigner signer = new AckLinkSigner("api-token", Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void roundTrip() {
        String token = signer.sign(List.of(3L, 7L, 12L));

        assertThat(token).matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
        assertThat(signer.verify(token)).contains(List.of(3L, 7L, 12L));
    }

    @Test
    void rejectsTamperedIds() {
        String token = signer.sign(List.of(3L));
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("3-4." + NOW.plus(Duration.ofDays(7)).getEpochSecond()).getBytes());
        String forged = forgedPayload + token.substring(token.indexOf('.'));

        assertThat(signer.verify(forged)).isEmpty();
    }

    @Test
    void rejectsOtherKeysAndGarbage() {
        String token = signer.sign(List.of(3L));
        var otherKey = new AckLinkSigner("another-token", Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(otherKey.verify(token)).isEmpty();
        assertThat(signer.verify("garbage")).isEmpty();
        assertThat(signer.verify("a.b")).isEmpty();
        assertThat(signer.verify("")).isEmpty();
    }

    @Test
    void expiresAfterSevenDays() {
        String token = signer.sign(List.of(3L));
        var later = new AckLinkSigner("api-token",
                Clock.fixed(NOW.plus(AckLinkSigner.VALIDITY).plusSeconds(1), ZoneOffset.UTC));

        assertThat(later.verify(token)).isEmpty();
    }
}
