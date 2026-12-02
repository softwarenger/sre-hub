package com.srehub.ack;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.srehub.config.SreHubProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * "Ustlen" baglantilari icin imzali, sureli token uretir ve dogrular.
 *
 * Token = base64url("1-2-3.SONGECERLILIK") + "." + base64url(HMAC-SHA256)
 * Anahtar API token'indan turetilir; token degisirse eski baglantilar gecersiz olur.
 * Token yalnizca hangi olaylarin ustlenilecegini tasir; ustlenen kisi sayfada ayrica girilir.
 */
@Component
public class AckLinkSigner {

    static final Duration VALIDITY = Duration.ofDays(7);
    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] key;
    private final Clock clock;

    @Autowired
    public AckLinkSigner(SreHubProperties properties) {
        this(properties.apiToken(), Clock.systemUTC());
    }

    AckLinkSigner(String apiToken, Clock clock) {
        this.key = sha256("sre-hub-ack-link:" + apiToken);
        this.clock = clock;
    }

    public String sign(Collection<Long> incidentIds) {
        if (incidentIds.isEmpty()) {
            throw new IllegalArgumentException("En az bir olay gerekli");
        }
        long expiresAt = clock.instant().plus(VALIDITY).getEpochSecond();
        String payload = incidentIds.stream().map(String::valueOf).collect(Collectors.joining("-"))
                + "." + expiresAt;
        return encode(payload.getBytes(StandardCharsets.US_ASCII)) + "." + encode(hmac(payload));
    }

    /** @return gecerli ve suresi dolmamis token'daki olay numaralari */
    public Optional<List<Long>> verify(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 2) {
                return Optional.empty();
            }
            String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.US_ASCII);
            byte[] signature = Base64.getUrlDecoder().decode(parts[1]);
            if (!MessageDigest.isEqual(hmac(payload), signature)) {
                return Optional.empty();
            }
            String[] fields = payload.split("\\.");
            if (fields.length != 2 || Instant.ofEpochSecond(Long.parseLong(fields[1])).isBefore(clock.instant())) {
                return Optional.empty();
            }
            return Optional.of(Arrays.stream(fields[0].split("-")).map(Long::valueOf).distinct().toList());
        } catch (IllegalArgumentException e) {
            // Bozuk base64 veya sayi
            return Optional.empty();
        }
    }

    private byte[] hmac(String payload) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(payload.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
