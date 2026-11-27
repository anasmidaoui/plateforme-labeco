package ma.labeco.identity.config;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jose.jwk.JWKSet;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import ma.labeco.common.security.DeploymentGuard;
import ma.labeco.common.security.IdentityPublicKeys;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.RsaKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Chargement de la clé qui signe tous les jetons d'identity-service. La lecture
 * des PEM elle-même est testée dans common-security (Rs256JwtTest) ; ici, ce
 * qui est propre à identity-service : fichier, environnement, JWKS, rotation.
 */
class IdentitySigningKeyTest {

    @TempDir
    Path folder;

    private static KeyPair rsa(int bits) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(bits);
        return generator.generateKeyPair();
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(US_ASCII)).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }

    private Path write(String name, String content) throws Exception {
        return Files.writeString(folder.resolve(name), content, US_ASCII);
    }

    private static SigningKeyProperties properties(String privateKeyPath, List<String> previous) {
        return new SigningKeyProperties(privateKeyPath, previous);
    }

    private static MockEnvironment environment(String name) {
        MockEnvironment environment = new MockEnvironment();
        if (name != null) {
            environment.setProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, name);
        }
        return environment;
    }

    private static String sign(IdentitySigningKey key, JwtClaimsSet.Builder claims) {
        return key.encoder().encode(JwtEncoderParameters.from(JwtKeys.header(), claims.build())).getTokenValue();
    }

    @Test
    void uneClePemValideEstChargeeEtSonKidEstCeluiDeRsaKeys() throws Exception {
        KeyPair keys = rsa(2048);
        Path file = write("identity-signing.pem", pem("PRIVATE KEY", keys.getPrivate().getEncoded()));

        // Une clé persistante est acceptée même en production.
        IdentitySigningKey key = IdentitySigningKey.load(properties(file.toString(), List.of()),
                environment("production"));

        assertThat(key.isTemporary()).isFalse();
        assertThat(key.keyId()).isEqualTo(RsaKeys.signingKey((RSAPrivateKey) keys.getPrivate()).getKeyID());
    }

    @Test
    void unFichierQuiNEstPasUneCleEstRefuseSansCiterSonContenu() throws Exception {
        Path file = write("broken.pem", "-----BEGIN PRIVATE KEY-----\nQ09OVEVOVS1TRUNSRVQ=\n-----END PRIVATE KEY-----\n");

        assertThatThrownBy(() -> IdentitySigningKey.load(properties(file.toString(), List.of()), environment(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(file.toString())
                .hasMessageNotContaining("Q09OVEVOVS1TRUNSRVQ");
    }

    @Test
    void unFichierAbsentEstSignaleParSonChemin() {
        Path missing = folder.resolve("absente.pem");

        assertThatThrownBy(() -> IdentitySigningKey.load(properties(missing.toString(), List.of()), environment(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("illisible")
                .hasMessageContaining(missing.toString());
    }

    @Test
    void uneCleDe1024BitsEstRefusee() throws Exception {
        Path file = write("weak.pem", pem("PRIVATE KEY", rsa(1024).getPrivate().getEncoded()));

        assertThatThrownBy(() -> IdentitySigningKey.load(properties(file.toString(), List.of()), environment(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2048");
    }

    @Test
    void sansCleLaProductionRefuseDeDemarrer() {
        for (String name : List.of("production", "staging")) {
            assertThatThrownBy(() -> IdentitySigningKey.load(properties("", List.of()), environment(name)))
                    .as(name)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("JWT_RSA_PRIVATE_KEY_PATH");
        }
    }

    @Test
    void sansCleLeDeveloppementObtientUneCleTemporaireAvecUnAvertissement() {
        Logger logger = (Logger) LoggerFactory.getLogger(IdentitySigningKey.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        IdentitySigningKey first;
        IdentitySigningKey second;
        try {
            first = IdentitySigningKey.load(properties("", List.of()), environment(null));
            second = IdentitySigningKey.load(properties("", List.of()), environment("test"));
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(first.isTemporary()).isTrue();
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .allMatch(message -> message.contains(
                        "WARNING: Temporary RSA development key generated. Do not use this key in production."))
                .hasSize(2);
        // Non persistante : chaque démarrage a sa clé, les jetons d'avant ne se vérifient plus.
        assertThat(second.keyId()).isNotEqualTo(first.keyId());
    }

    @Test
    void laMemeCleSigneSessionsEtJetonsDeServiceVerifiablesParLeJwksSansSesParametresPrives() throws Exception {
        IdentitySigningKey key = IdentitySigningKey.load(properties("", List.of()), environment(null));
        Instant now = Instant.now();
        String service = sign(key, JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER).subject("catalog-service").audience(List.of("pricing-service"))
                .issuedAt(now).expiresAt(now.plusSeconds(300)).claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE));
        String session = sign(key, JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER).subject(UUID.randomUUID().toString())
                .audience(List.of(JwtKeys.SESSION_AUDIENCE)).issuedAt(now).expiresAt(now.plusSeconds(3600))
                .claim(JwtKeys.ROLE_CLAIM, "admin")
                .claim(JwtKeys.AMR_CLAIM, List.of("pwd", "otp", "mfa"))
                .claim(JwtKeys.AUTH_TIME_CLAIM, now.getEpochSecond()));

        JWKSet published = JWKSet.parse(key.jwkSet());
        IdentityPublicKeys verifier = IdentityPublicKeys.of(published);
        Jwt verifiedService = verifier.services("pricing-service").decode(service);
        Jwt verifiedSession = verifier.sessions().decode(session);

        assertThat(verifiedService.getHeaders()).containsEntry("kid", key.keyId());
        assertThat(verifiedSession.getHeaders()).containsEntry("kid", key.keyId()).containsEntry("alg", "RS256");
        assertThat(published.getKeys()).allSatisfy(jwk -> assertThat(jwk.isPrivate()).isFalse());
        assertThat(published.toString(false)).doesNotContain("\"d\"", "\"p\"", "\"q\"", "\"dp\"", "\"dq\"", "\"qi\"");
        assertThat(key.publicKeys().getKeys()).allSatisfy(jwk -> assertThat(jwk.isPrivate()).isFalse());
        RSAPublicKey publicKey = published.getKeyByKeyId(key.keyId()).toRSAKey().toRSAPublicKey();
        assertThat(key.toString()).contains(key.keyId()).doesNotContain(publicKey.getModulus().toString());
    }

    @Test
    void pendantUneRotationLAncienneClePubliqueResteVerifiableMaisNeSignePlus() throws Exception {
        KeyPair previous = rsa(2048);
        Path previousPublic = write("previous.pub.pem", pem("PUBLIC KEY", previous.getPublic().getEncoded()));
        KeyPair current = rsa(2048);
        Path currentPrivate = write("current.pem", pem("PRIVATE KEY", current.getPrivate().getEncoded()));

        IdentitySigningKey key = IdentitySigningKey.load(
                properties(currentPrivate.toString(), List.of(previousPublic.toString())), environment(null));

        String previousKid = RsaKeys.verificationKey((RSAPublicKey) previous.getPublic()).getKeyID();
        assertThat(JWKSet.parse(key.jwkSet()).getKeys()).extracting(jwk -> jwk.getKeyID())
                .containsExactly(key.keyId(), previousKid);
        assertThat(key.keyId()).isNotEqualTo(previousKid);
    }
}
