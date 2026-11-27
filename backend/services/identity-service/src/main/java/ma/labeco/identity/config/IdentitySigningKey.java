package ma.labeco.identity.config;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import ma.labeco.common.security.DeploymentGuard;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.RsaKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jwt.JwtEncoder;

/**
 * Clé RSA qui signe tous les jetons d'identity-service (RS256) : les sessions
 * des personnes ({@code TokenService}) et les jetons de service
 * ({@code ServiceTokenIssuer}). identity-service est le seul à la détenir ; les
 * services qui vérifient ne reçoivent que sa partie publique, par le JWKS.
 *
 * <p>Une seule clé, un seul encodeur ({@link JwtKeys#encoder}) : aucune seconde
 * implémentation cryptographique. Ce qui sépare les deux catégories de jetons
 * n'est pas la clé, mais leur contenu (audience, rôle), que chaque vérificateur
 * exige.
 *
 * <p>Ni la clé privée ni son PEM n'apparaissent dans {@link #toString()}, les
 * journaux ou les messages d'erreur.
 */
public final class IdentitySigningKey {

    private static final Logger log = LoggerFactory.getLogger(IdentitySigningKey.class);

    /** Réglage qui fournit la clé persistante, tel que l'exploitant le voit. */
    static final String SETTING = "JWT_RSA_PRIVATE_KEY_PATH (labeco.jwt.rsa.private-key-path)";

    private final RSAKey signingKey;
    private final List<JWK> published;
    private final JwtEncoder encoder;
    private final boolean temporary;

    IdentitySigningKey(RSAPrivateKey privateKey, List<RSAPublicKey> previousPublicKeys, boolean temporary) {
        this.signingKey = RsaKeys.signingKey(privateKey);
        List<JWK> keys = new ArrayList<>();
        keys.add(signingKey.toPublicJWK());
        for (RSAPublicKey previous : previousPublicKeys) {
            RSAKey jwk = RsaKeys.verificationKey(previous);
            if (!jwk.getKeyID().equals(signingKey.getKeyID())) {
                keys.add(jwk);
            }
        }
        this.published = List.copyOf(keys);
        this.encoder = JwtKeys.encoder(signingKey);
        this.temporary = temporary;
    }

    /**
     * Clé du fichier configuré ; sans fichier, clé temporaire, refusée hors
     * développement et test ({@link DeploymentGuard}).
     */
    public static IdentitySigningKey load(SigningKeyProperties properties, Environment environment) {
        List<RSAPublicKey> previous = properties.previousPublicKeyPaths().stream()
                .map(path -> read(path, RsaKeys::publicKey, "Cle publique precedente"))
                .toList();
        if (properties.privateKeyPath().isEmpty()) {
            DeploymentGuard.requirePersistentSigningKey(environment, SETTING);
            IdentitySigningKey key = new IdentitySigningKey(generate(), previous, true);
            log.warn("WARNING: Temporary RSA development key generated. Do not use this key in production. "
                    + "Les jetons signes avec elle (sessions et jetons de service) deviennent invalides au "
                    + "redemarrage (kid={}).", key.keyId());
            return key;
        }
        IdentitySigningKey key = new IdentitySigningKey(
                read(properties.privateKeyPath(), RsaKeys::privateKey, "Cle privee RSA"), previous, false);
        log.info("Cle de signature des jetons (sessions et jetons de service) chargee : kid={}, "
                + "{} cle(s) publiee(s)", key.keyId(), key.published.size());
        return key;
    }

    /** Signe les sessions et les jetons de service. */
    public JwtEncoder encoder() {
        return encoder;
    }

    /** Identifiant (kid) de la clé qui signe, recopié dans l'en-tête de chaque jeton. */
    public String keyId() {
        return signingKey.getKeyID();
    }

    public boolean isTemporary() {
        return temporary;
    }

    /**
     * Clés publiques : la clé qui signe, puis celles d'une rotation en cours.
     * Aucun paramètre privé (d, p, q, dp, dq, qi).
     */
    public JWKSet publicKeys() {
        return new JWKSet(published);
    }

    /** Les mêmes clés publiques, au format JWKS (RFC 7517) servi par GET /.well-known/jwks.json. */
    public Map<String, Object> jwkSet() {
        return publicKeys().toJSONObject(true);
    }

    @Override
    public String toString() {
        return "IdentitySigningKey[kid=" + keyId() + ", temporary=" + temporary + ", published=" + published.size()
                + "]";
    }

    private static RSAPrivateKey generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(RsaKeys.MIN_BITS, new SecureRandom());
            return (RSAPrivateKey) generator.generateKeyPair().getPrivate();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Generation RSA indisponible sur cette JVM.", e);
        }
    }

    /** Lit un fichier PEM ; l'erreur cite le chemin, jamais le contenu. */
    private static <T> T read(String path, Function<InputStream, T> parser, String what) {
        try (InputStream in = Files.newInputStream(Path.of(path))) {
            return parser.apply(in);
        } catch (IOException | InvalidPathException e) {
            throw new IllegalStateException(what + " illisible : " + path + " (" + e.getClass().getSimpleName()
                    + ").");
        } catch (IllegalStateException e) {
            throw new IllegalStateException(what + " refusee (" + path + ") : " + e.getMessage(), e);
        }
    }
}
