package ma.labeco.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import ma.labeco.common.security.FakeIdentity.Reply;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Jetons et JWKS de test, partagés avec les tests des services (test-jar de
 * common-security). Sessions des personnes et jetons de service sont signés
 * RS256 par la clé « d'identity-service » des tests, générée pour les tests,
 * jamais celle d'un déploiement.
 */
public final class TokenFixtures {

    public static final String JWKS_PATH = "/.well-known/jwks.json";

    /** Clé de signature d'identity-service dans les tests. */
    public static final KeyPair IDENTITY_KEYS = generate();

    /**
     * Secret HS256 de développement d'avant la migration (application.yml,
     * docker-compose.yml) : connu de tous, il ne doit plus rien ouvrir.
     */
    public static final String OLD_HS256_DEV_SECRET = "dev-only-labeco-jwt-secret-change-me-in-production";

    private TokenFixtures() {
    }

    // --- Clés et JWKS ------------------------------------------------------------

    public static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Parties publiques de ces clés, comme identity-service les publie. */
    public static JWKSet jwkSet(KeyPair... keys) {
        List<JWK> published = Arrays.stream(keys)
                .map(pair -> (JWK) RsaKeys.verificationKey((RSAPublicKey) pair.getPublic()))
                .toList();
        return new JWKSet(published);
    }

    /** JWKS qui publie la partie publique de ces clés, et rien d'autre. */
    public static String jwks(KeyPair... keys) {
        return jwkSet(keys).toString(true);
    }

    /** Vérificateurs sans réseau, sur la partie publique de ces clés (par défaut, IDENTITY_KEYS). */
    public static IdentityPublicKeys publicKeys(KeyPair... keys) {
        return IdentityPublicKeys.of(jwkSet(keys.length == 0 ? new KeyPair[] {IDENTITY_KEYS} : keys));
    }

    /** identity-service simulé qui publie le JWKS de ces clés (par défaut, IDENTITY_KEYS). */
    public static FakeIdentity jwksServer(KeyPair... keys) {
        try {
            FakeIdentity server = FakeIdentity.start();
            publish(server, keys.length == 0 ? new KeyPair[] {IDENTITY_KEYS} : keys);
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Change les clés publiées, comme lors d'une rotation. */
    public static void publish(FakeIdentity server, KeyPair... keys) {
        String body = jwks(keys);
        server.respond(request -> JWKS_PATH.equals(request.path())
                ? Reply.json(200, body)
                : Reply.json(404, "{}"));
    }

    /**
     * Adresse du JWKS d'un identity-service simulé qui publie IDENTITY_KEYS,
     * partagé par tous les tests d'une même JVM et jamais modifié. La même
     * adresse partout laisse Spring réutiliser un contexte d'une classe de test
     * à l'autre.
     */
    public static String jwksUri() {
        return SharedJwks.SERVER.url() + JWKS_PATH;
    }

    private static final class SharedJwks {
        static final FakeIdentity SERVER = jwksServer(IDENTITY_KEYS);
    }

    /**
     * Fichier PEM PKCS#8 de la clé privée IDENTITY_KEYS, écrit une fois par JVM
     * dans un fichier temporaire effacé à la sortie : identity-service le charge
     * dans ses tests (labeco.jwt.rsa.private-key-path), et signe alors avec la
     * même clé que ces fixtures. Une clé de test, jamais celle d'un déploiement.
     */
    public static String identityPrivateKeyFile() {
        return PrivateKeyFile.PATH;
    }

    private static final class PrivateKeyFile {
        static final String PATH = write();

        private static String write() {
            try {
                Path file = Files.createTempFile("labeco-test-identity-", ".pem");
                file.toFile().deleteOnExit();
                String pem = "-----BEGIN PRIVATE KEY-----\n"  // gitleaks:allow
                        + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                                .encodeToString(IDENTITY_KEYS.getPrivate().getEncoded())
                        + "\n-----END PRIVATE KEY-----\n";
                Files.writeString(file, pem, StandardCharsets.US_ASCII);
                return file.toString();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /** Clé d'un faussaire : jamais publiée. */
    private static final class Forger {
        static final KeyPair KEYS = generate();
    }

    // --- Claims ------------------------------------------------------------------

    /**
     * Session d'une personne telle qu'identity-service l'émet (sans le
     * laboratoire), valable 1 h, pour un compte au hasard. Un administrateur
     * a passé le MFA (amr pwd, otp, mfa) ; un client, le mot de passe seul.
     *
     * @param role « client » ou « admin »
     */
    public static JwtClaimsSet.Builder sessionClaims(String role) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(UUID.randomUUID().toString())
                .audience(List.of(JwtKeys.SESSION_AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofHours(1)))
                .claim(JwtKeys.EMAIL_CLAIM, role + "@labo.test")
                .claim(JwtKeys.ROLE_CLAIM, role)
                .claim(JwtKeys.AMR_CLAIM, JwtKeys.ADMIN_ROLE.equals(role)
                        ? List.of(JwtKeys.AMR_PASSWORD, JwtKeys.AMR_ONE_TIME_PASSWORD, JwtKeys.AMR_MULTI_FACTOR)
                        : List.of(JwtKeys.AMR_PASSWORD))
                .claim(JwtKeys.AUTH_TIME_CLAIM, now.getEpochSecond());
    }

    /**
     * Session d'administrateur SANS preuve MFA (mot de passe seul), comme en
     * émettait identity-service avant le MFA : refusée partout.
     */
    public static JwtClaimsSet.Builder adminClaimsWithoutMfa() {
        return adminClaims().claim(JwtKeys.AMR_CLAIM, List.of(JwtKeys.AMR_PASSWORD));
    }

    /** Session d'un client, rattaché à ce laboratoire. */
    public static JwtClaimsSet.Builder clientClaims(long organizationId) {
        return sessionClaims("client").claim(JwtKeys.ORG_CLAIM, organizationId);
    }

    /** Session d'un administrateur (console) : aucun laboratoire. */
    public static JwtClaimsSet.Builder adminClaims() {
        return sessionClaims("admin");
    }

    /** Claims d'un jeton de service valable 5 minutes ; audience et scope facultatifs. */
    public static JwtClaimsSet.Builder serviceClaims(String subject, String audience, String scope) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE);
        if (audience != null) {
            claims.audience(List.of(audience));
        }
        if (scope != null) {
            claims.claim(JwtKeys.SCOPE_CLAIM, scope);
        }
        return claims;
    }

    // --- Signature ---------------------------------------------------------------

    /** Jeton RS256 signé par la clé d'identity-service des tests. */
    public static String sign(JwtClaimsSet.Builder claims) {
        return sign(IDENTITY_KEYS, claims);
    }

    /** Jeton RS256 signé par une autre clé (le kid est celui de cette clé). */
    public static String sign(KeyPair keys, JwtClaimsSet.Builder claims) {
        return JwtKeys.encoder(RsaKeys.signingKey((RSAPrivateKey) keys.getPrivate()))
                .encode(JwtEncoderParameters.from(JwtKeys.header(), claims.build()))
                .getTokenValue();
    }

    /** En-tête Authorization d'un jeton signé par la clé d'identity-service des tests. */
    public static String bearer(JwtClaimsSet.Builder claims) {
        return "Bearer " + sign(claims);
    }

    /**
     * Jeton signé par la clé d'un faussaire, mais sous le kid de la vraie clé :
     * la signature ne correspond pas à la clé publique que ce kid désigne.
     */
    public static String signWithForeignKeyUnderKnownKid(JwtClaimsSet.Builder claims) {
        String knownKid = RsaKeys.verificationKey((RSAPublicKey) IDENTITY_KEYS.getPublic()).getKeyID();
        RSAKey forged = new RSAKey.Builder((RSAPublicKey) Forger.KEYS.getPublic())
                .privateKey(Forger.KEYS.getPrivate())
                .keyID(knownKid)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        return JwtKeys.encoder(forged)
                .encode(JwtEncoderParameters.from(JwtKeys.header(), claims.build()))
                .getTokenValue();
    }

    /** Jeton HS256, l'ancien format des sessions : un secret suffit à le fabriquer. */
    public static String signHs256(String secret, JwtClaimsSet.Builder claims) {
        return signHs256(secret.getBytes(StandardCharsets.UTF_8), claims);
    }

    /** Jeton HS256 avec un secret quelconque, par exemple la clé publique (confusion d'algorithme). */
    public static String signHs256(byte[] secret, JwtClaimsSet.Builder claims) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(secret))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).type("JWT").build(),
                        claims.build()))
                .getTokenValue();
    }

    /** Jeton non signé (alg none) : n'importe qui peut l'écrire. */
    public static String unsigned(JwtClaimsSet.Builder claims) {
        JWTClaimsSet.Builder nimbus = new JWTClaimsSet.Builder();
        claims.build().getClaims().forEach((name, value) ->
                nimbus.claim(name, value instanceof Instant instant ? Date.from(instant) : value));
        return new PlainJWT(nimbus.build()).serialize();
    }

    // --- Sessions refusées -------------------------------------------------------

    /** Un jeton refusé, et la seule raison de son refus. */
    public record Rejected(String reason, String token) {

        @Override
        public String toString() {
            return reason;
        }
    }

    /**
     * Variantes d'une session valide qu'aucune route des personnes ne doit
     * accepter, chacune pour une seule raison : sauf mention, signées par la
     * clé d'identity-service des tests, pour que le refus tienne à la raison
     * annoncée et à rien d'autre.
     *
     * @param valid session acceptée telle quelle, ex. {@code adminClaims().build()}
     */
    public static List<Rejected> rejectedSessions(JwtClaimsSet valid) {
        Instant now = Instant.now();
        List<Rejected> rejected = new ArrayList<>(commonRejections(valid, now));
        // Session d'administrateur : sans preuve d'authentification multifacteur, refusée.
        if (JwtKeys.ADMIN_ROLE.equals(valid.getClaimAsString(JwtKeys.ROLE_CLAIM))) {
            rejected.add(new Rejected("administrateur sans amr (jeton d'avant le MFA)", sign(JwtClaimsSet.from(valid)
                    .claims(claims -> {
                        claims.remove(JwtKeys.AMR_CLAIM);
                        claims.remove(JwtKeys.AUTH_TIME_CLAIM);
                    }))));
            rejected.add(new Rejected("administrateur, mot de passe seul (amr pwd)", sign(JwtClaimsSet.from(valid)
                    .claim(JwtKeys.AMR_CLAIM, List.of(JwtKeys.AMR_PASSWORD)))));
            rejected.add(new Rejected("administrateur, mfa sans auth_time", sign(JwtClaimsSet.from(valid)
                    .claims(claims -> claims.remove(JwtKeys.AUTH_TIME_CLAIM)))));
            rejected.add(new Rejected("administrateur, mfa en texte au lieu d'une liste", sign(JwtClaimsSet.from(valid)
                    .claim(JwtKeys.AMR_CLAIM, "pwd otp mfa"))));
        }
        return rejected;
    }

    private static List<Rejected> commonRejections(JwtClaimsSet valid, Instant now) {
        return List.of(
                new Rejected("expiree", sign(JwtClaimsSet.from(valid)
                        .issuedAt(now.minus(Duration.ofHours(2))).expiresAt(now.minus(Duration.ofHours(1))))),
                new Rejected("signature invalide (autre cle sous le kid publie)",
                        signWithForeignKeyUnderKnownKid(JwtClaimsSet.from(valid))),
                new Rejected("kid inconnu (cle non publiee)", sign(Forger.KEYS, JwtClaimsSet.from(valid))),
                new Rejected("mauvais emetteur", sign(JwtClaimsSet.from(valid).issuer("https://pirate.example"))),
                new Rejected("HS256 signe avec l'ancien secret de developpement",
                        signHs256(OLD_HS256_DEV_SECRET, JwtClaimsSet.from(valid))),
                new Rejected("HS256 signe avec la cle publique pour secret",
                        signHs256(IDENTITY_KEYS.getPublic().getEncoded(), JwtClaimsSet.from(valid))),
                new Rejected("non signee (alg none)", unsigned(JwtClaimsSet.from(valid))),
                new Rejected("sans expiration", sign(JwtClaimsSet.from(valid)
                        .claims(claims -> claims.remove(JwtClaimNames.EXP)))),
                new Rejected("sans audience", sign(JwtClaimsSet.from(valid)
                        .claims(claims -> claims.remove(JwtClaimNames.AUD)))),
                new Rejected("adressee a un service", sign(JwtClaimsSet.from(valid)
                        .audience(List.of(ServiceNames.INVENTORY)))),
                new Rejected("sans sujet", sign(JwtClaimsSet.from(valid)
                        .claims(claims -> claims.remove(JwtClaimNames.SUB)))),
                new Rejected("role inconnu", sign(JwtClaimsSet.from(valid).claim(JwtKeys.ROLE_CLAIM, "superadmin"))),
                new Rejected("role service", sign(JwtClaimsSet.from(valid)
                        .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE))),
                new Rejected("jeton de service", sign(serviceClaims(ServiceNames.CATALOG, ServiceNames.PRICING,
                        ServicePermission.PRICING_READ.name()))),
                new Rejected("jeton de service adresse a l'API des personnes",
                        sign(serviceClaims(ServiceNames.CATALOG, JwtKeys.SESSION_AUDIENCE,
                                ServicePermission.PRICING_READ.name()))));
    }
}
