package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

class TokenServiceTest {

    private static final JwtProperties PROPERTIES =
            new JwtProperties("test-secret-de-trente-deux-octets-au-moins", Duration.ofHours(8));
    private static final UUID SUBJECT = UUID.fromString("3f1c2b9e-0d7a-4c5e-9b1f-2a6d8e4c7b10");

    private final JwtDecoder decoder = JwtKeys.decoder(PROPERTIES.key());

    private TokenService serviceAt(Instant now) {
        return new TokenService(JwtKeys.encoder(PROPERTIES.key()), PROPERTIES, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void emetUnJetonQueLeDecodeurAccepte() {
        Instant now = Instant.now();
        TokenService.IssuedToken token = serviceAt(now).issue(SUBJECT, "client@labeco.ma", "client", 7L);

        Jwt jwt = decoder.decode(token.value());

        assertThat(jwt.getSubject()).isEqualTo(SUBJECT.toString());
        assertThat(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("client");
        assertThat(jwt.getClaimAsString(JwtKeys.EMAIL_CLAIM)).isEqualTo("client@labeco.ma");
        assertThat(((Number) jwt.getClaim(JwtKeys.ORG_CLAIM)).longValue()).isEqualTo(7L);
        assertThat(token.expiresAt()).isEqualTo(now.plus(Duration.ofHours(8)));
    }

    @Test
    void unAdministrateurNePorteAucunLaboratoire() {
        Jwt jwt = decoder.decode(serviceAt(Instant.now()).issue(SUBJECT, "admin@labeco.ma", "admin", null).value());

        assertThat(jwt.hasClaim(JwtKeys.ORG_CLAIM)).isFalse();
        assertThat(JwtKeys.roleAuthorities().convert(jwt))
                .extracting(authority -> authority.getAuthority())
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void refuseUnJetonExpire() {
        String expired = serviceAt(Instant.now().minus(Duration.ofHours(9)))
                .issue(SUBJECT, "client@labeco.ma", "client", 7L).value();

        assertThatThrownBy(() -> decoder.decode(expired)).isInstanceOf(JwtException.class);
    }

    @Test
    void refuseUnJetonSigneAvecUneAutreCle() {
        JwtProperties other = new JwtProperties("une-autre-cle-de-trente-deux-octets-xx", Duration.ofHours(8));
        String forged = new TokenService(JwtKeys.encoder(other.key()), other, Clock.systemUTC())
                .issue(SUBJECT, "admin@labeco.ma", "admin", null).value();

        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void exigeUnSecretDAuMoinsTrenteDeuxOctets() {
        assertThatThrownBy(() -> new JwtProperties("trop-court", Duration.ofHours(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 octets");
    }
}
