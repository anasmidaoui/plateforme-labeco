package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

/**
 * Signature RS256 et verification par cle publique, pour les deux categories
 * de jetons. Cles generees pour le test, jamais celles d'un deploiement.
 */
class Rs256JwtTest {

    private static final KeyPair IDENTITY_KEYS = generate(2048);
    private static final KeyPair OTHER_KEYS = generate(2048);

    private static final RSAPublicKey PUBLIC_KEY = (RSAPublicKey) IDENTITY_KEYS.getPublic();
    private static final RSAKey SIGNING_KEY = RsaKeys.signingKey((RSAPrivateKey) IDENTITY_KEYS.getPrivate());
    private static final JwtEncoder IDENTITY = JwtKeys.encoder(SIGNING_KEY);

    private static final IdentityPublicKeys PUBLISHED =
            IdentityPublicKeys.of(new JWKSet(RsaKeys.verificationKey(PUBLIC_KEY)));
    private static final JwtDecoder SESSIONS = PUBLISHED.sessions();
    private static final JwtDecoder PRICING = PUBLISHED.services("pricing-service");
    private static final JwtDecoder INVENTORY = PUBLISHED.services("inventory-service");

    private static KeyPair generate(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Jeton de session, tel qu'identity-service l'emet : audience de l'API LabEco. */
    private static JwtClaimsSet.Builder session(String role) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(UUID.randomUUID().toString())
                .audience(List.of(JwtKeys.SESSION_AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofHours(1)))
                .claim(JwtKeys.EMAIL_CLAIM, "achat@labo.ma")
                .claim(JwtKeys.ROLE_CLAIM, role)
                // Un administrateur a passé le MFA : amr et auth_time, comme identity-service les émet.
                .claim(JwtKeys.AMR_CLAIM, "admin".equals(role) ? List.of("pwd", "otp", "mfa") : List.of("pwd"))
                .claim(JwtKeys.AUTH_TIME_CLAIM, now.getEpochSecond());
    }

    /** Jeton de catalog-service pour un service destinataire. */
    private static JwtClaimsSet.Builder service(String audience) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject("catalog-service")
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(5)))
                .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE)
                .claim("scope", "pricing:read");
        return audience == null ? claims : claims.audience(List.of(audience));
    }

    private static String sign(JwtEncoder encoder, JwtClaimsSet.Builder claims) {
        return encoder.encode(JwtEncoderParameters.from(JwtKeys.header(), claims.build())).getTokenValue();
    }

    private static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
                + "\n-----END " + type + "-----\n";
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    // --- Signature ---------------------------------------------------------------

    @Test
    void unJetonSigneParIdentityEstAccepteAvecSesClaims() {
        Jwt jwt = SESSIONS.decode(sign(IDENTITY, session("admin")));

        assertThat(jwt.getHeaders()).containsEntry("alg", "RS256")
                .containsEntry("typ", "JWT")
                .containsEntry("kid", SIGNING_KEY.getKeyID());
        assertThat(jwt.getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("admin");
        // getIssuer() convertit en URL : « labeco-identity » n'en est pas une.
        assertThat(jwt.getClaimAsString("iss")).isEqualTo(JwtKeys.ISSUER);
    }

    @Test
    void leKidEstLEmpreinteDeLaClePubliqueEtLaVersionPubliqueNaPasDePartiePrivee() {
        RSAKey published = RsaKeys.verificationKey(PUBLIC_KEY);

        assertThat(published.getKeyID()).isEqualTo(SIGNING_KEY.getKeyID());
        assertThat(published.isPrivate()).isFalse();
        assertThat(published.toJSONString()).doesNotContain("\"d\"", "\"p\"", "\"q\"");
    }

    @Test
    void uneClePubliqueNePeutPasSigner() {
        assertThatThrownBy(() -> JwtKeys.encoder(RsaKeys.verificationKey(PUBLIC_KEY)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void unJetonSigneParUneAutreCleEstRefuse() {
        JwtEncoder forger = JwtKeys.encoder(RsaKeys.signingKey((RSAPrivateKey) OTHER_KEYS.getPrivate()));

        assertThatThrownBy(() -> SESSIONS.decode(sign(forger, session("admin"))))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unJetonHs256EstRefuseMemeSigneAvecLaClePubliquePriseCommeSecret() {
        // Confusion d'algorithme : la cle publique, connue de tous, sert de secret HMAC.
        String forged = TokenFixtures.signHs256(PUBLIC_KEY.getEncoded(), session("admin"));

        assertThatThrownBy(() -> SESSIONS.decode(forged)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> PRICING.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void unJetonNonSigneEstRefuse() {
        String payload = "{\"iss\":\"labeco-identity\",\"sub\":\"x\",\"aud\":\"labeco-api\",\"role\":\"admin\","
                + "\"exp\":" + Instant.now().plusSeconds(3600).getEpochSecond() + "}";
        String unsigned = base64Url("{\"alg\":\"none\"}") + "." + base64Url(payload) + ".";

        assertThatThrownBy(() -> SESSIONS.decode(unsigned)).isInstanceOf(JwtException.class);
    }

    @Test
    void unJetonMalformeEstRefuse() {
        assertThatThrownBy(() -> SESSIONS.decode("pas-un-jeton")).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> PRICING.decode("pas-un-jeton")).isInstanceOf(JwtException.class);
    }

    // --- Validite ----------------------------------------------------------------

    @Test
    void unJetonExpireEstRefuse() {
        Instant past = Instant.now().minus(Duration.ofMinutes(10));
        String expired = sign(IDENTITY, session("client").issuedAt(past).expiresAt(past.plusSeconds(300)));

        assertThatThrownBy(() -> SESSIONS.decode(expired)).isInstanceOf(JwtException.class);
    }

    @Test
    void unJetonSansExpirationEstRefuse() {
        String eternal = sign(IDENTITY, JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject("u")
                .audience(List.of(JwtKeys.SESSION_AUDIENCE))
                .claim(JwtKeys.ROLE_CLAIM, "admin"));

        assertThatThrownBy(() -> SESSIONS.decode(eternal)).isInstanceOf(JwtException.class);
    }

    @Test
    void unEmetteurInconnuEstRefuse() {
        String foreign = sign(IDENTITY, session("admin").issuer("https://pirate.example"));

        assertThatThrownBy(() -> SESSIONS.decode(foreign)).isInstanceOf(JwtException.class);
    }

    // --- Audience ----------------------------------------------------------------

    @Test
    void unJetonDeServiceNEstAccepteQueParSonDestinataire() {
        String forPricing = sign(IDENTITY, service("pricing-service"));

        assertThat(PRICING.decode(forPricing).getSubject()).isEqualTo("catalog-service");
        assertThatThrownBy(() -> INVENTORY.decode(forPricing)).isInstanceOf(JwtException.class);
    }

    @Test
    void unJetonDeServiceSansAudienceEstRefusePartout() {
        String unaddressed = sign(IDENTITY, service(null));

        assertThatThrownBy(() -> PRICING.decode(unaddressed)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> INVENTORY.decode(unaddressed)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> SESSIONS.decode(unaddressed)).isInstanceOf(JwtException.class);
    }

    @Test
    void uneSessionEstRefuseeParLesVerificateursDeServiceEtUnJetonDeServiceParCeluiDesSessions() {
        String session = sign(IDENTITY, session("admin"));
        String forPricing = sign(IDENTITY, service("pricing-service"));

        assertThat(SESSIONS.decode(session).getClaimAsString(JwtKeys.ROLE_CLAIM)).isEqualTo("admin");
        assertThatThrownBy(() -> PRICING.decode(session)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> INVENTORY.decode(session)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> SESSIONS.decode(forPricing)).isInstanceOf(JwtException.class);
    }

    @Test
    void uneSessionSansAudienceNEstPlusAcceptee() {
        // Aucune session RS256 n'a jamais ete emise sans audience : pas de compatibilite a garder.
        String unaddressed = sign(IDENTITY, session("client").claims(claims -> claims.remove(JwtClaimNames.AUD)));

        assertThatThrownBy(() -> SESSIONS.decode(unaddressed)).isInstanceOf(JwtException.class);
    }

    @Test
    void uneSessionAdresseeAUnServiceEstRefusee() {
        String misdirected = sign(IDENTITY, session("admin").audience(List.of("inventory-service")));

        assertThatThrownBy(() -> SESSIONS.decode(misdirected)).isInstanceOf(JwtException.class);
    }

    @Test
    void unVerificateurSansNomDeServiceNEstPasConstruit() {
        assertThatThrownBy(() -> PUBLISHED.services(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // --- Cles PEM ----------------------------------------------------------------

    @Test
    void lesClesPemProduitesParOpensslSontLuesEtLaClePubliqueSeDeduitDeLaPrivee() {
        RSAPrivateKey privateKey = RsaKeys.privateKey(pem("PRIVATE KEY", IDENTITY_KEYS.getPrivate().getEncoded()));
        RSAPublicKey publicKey = RsaKeys.publicKey(pem("PUBLIC KEY", PUBLIC_KEY.getEncoded()));

        assertThat(privateKey).isEqualTo(IDENTITY_KEYS.getPrivate());
        assertThat(publicKey).isEqualTo(PUBLIC_KEY);
        assertThat(RsaKeys.publicKeyOf(privateKey)).isEqualTo(PUBLIC_KEY);
    }

    @Test
    void uneCleDe1024BitsEstRefusee() {
        KeyPair weak = generate(1024);

        assertThatThrownBy(() -> RsaKeys.privateKey(pem("PRIVATE KEY", weak.getPrivate().getEncoded())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2048");
        assertThatThrownBy(() -> RsaKeys.publicKey(pem("PUBLIC KEY", weak.getPublic().getEncoded())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void uneClePkcs1EstRefuseeAvecLaCommandeDeConversionSansCiterLaCle() {
        String pkcs1 = "-----BEGIN RSA PRIVATE KEY-----\nTUlJQ0VDUkVU\n-----END RSA PRIVATE KEY-----\n";

        assertThatThrownBy(() -> RsaKeys.privateKey(pkcs1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("openssl pkcs8 -topk8")
                .hasMessageNotContaining("TUlJQ0VDUkVU");
    }

    @Test
    void uneCleAbsenteEstSignaleeClairement() {
        assertThatThrownBy(() -> RsaKeys.privateKey("  "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("absente");
    }
}
