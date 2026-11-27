package ma.labeco.common.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import org.springframework.security.converter.RsaKeyConverters;

/**
 * Clés RSA des jetons signés en RS256.
 *
 * <p>identity-service est le seul à détenir la clé PRIVÉE : il signe. Les autres
 * services ne connaissent que la clé PUBLIQUE : ils vérifient un jeton mais ne
 * peuvent pas en fabriquer un, comme le permettait l'ancien secret partagé.
 *
 * <p>Formats PEM produits par openssl : clé privée PKCS#8
 * (« -----BEGIN PRIVATE KEY----- », {@code openssl genpkey -algorithm RSA}),  // gitleaks:allow
 * clé publique X.509 (« -----BEGIN PUBLIC KEY----- », {@code openssl pkey -pubout}).
 *
 * <p>Attention : {@link RSAKey#toString()} écrit la partie privée d'une clé de
 * signature. Ni elle ni le PEM ne doivent jamais passer dans un journal ; les
 * messages d'erreur de cette classe ne citent aucun octet de clé.
 */
public final class RsaKeys {

    /** En dessous, une clé RSA est jugée trop faible (NIST SP 800-57 : 2048 bits au minimum). */
    public static final int MIN_BITS = 2048;

    private RsaKeys() {
    }

    /** Clé privée PKCS#8 lue dans un flux (fichier monté, ressource de test). */
    public static RSAPrivateKey privateKey(InputStream pem) {
        RSAPrivateKey key;
        try {
            key = RsaKeyConverters.pkcs8().convert(pem);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Clé privée RSA illisible : format PEM PKCS#8 attendu "
                    + "(« -----BEGIN PRIVATE KEY----- »). Une clé « BEGIN RSA PRIVATE KEY » se convertit avec "  // gitleaks:allow
                    + "openssl pkcs8 -topk8 -nocrypt.", e);
        }
        requireStrength(key.getModulus());
        return key;
    }

    /** Clé privée PKCS#8 passée en texte (variable d'environnement). */
    public static RSAPrivateKey privateKey(String pem) {
        return privateKey(stream(pem));
    }

    /** Clé publique X.509 lue dans un flux. */
    public static RSAPublicKey publicKey(InputStream pem) {
        RSAPublicKey key;
        try {
            key = RsaKeyConverters.x509().convert(pem);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(
                    "Clé publique RSA illisible : format PEM X.509 attendu (« -----BEGIN PUBLIC KEY----- »).", e);
        }
        requireStrength(key.getModulus());
        return key;
    }

    public static RSAPublicKey publicKey(String pem) {
        return publicKey(stream(pem));
    }

    /**
     * Clé publique déduite de la clé privée : identity-service n'a ainsi qu'un
     * fichier à recevoir, et les deux moitiés ne peuvent pas diverger.
     */
    public static RSAPublicKey publicKeyOf(RSAPrivateKey key) {
        if (!(key instanceof RSAPrivateCrtKey crt)) {
            throw new IllegalStateException(
                    "La clé privée RSA ne contient pas son exposant public : clé PKCS#8 complète attendue.");
        }
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Clé publique RSA impossible à reconstituer.", e);
        }
    }

    /**
     * Clé de signature d'identity-service : privée et publique, réservée à
     * RS256. Son identifiant (kid) est l'empreinte RFC 7638 de la partie
     * publique : il change avec la clé, ce qui permet la rotation sans réglage.
     */
    public static RSAKey signingKey(RSAPrivateKey key) {
        return describe(new RSAKey.Builder(publicKeyOf(key)).privateKey(key));
    }

    /** Partie publique seule, celle que les services vérificateurs reçoivent (JWKS). */
    public static RSAKey verificationKey(RSAPublicKey key) {
        requireStrength(key.getModulus());
        return describe(new RSAKey.Builder(key));
    }

    private static RSAKey describe(RSAKey.Builder builder) {
        try {
            return builder
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .keyIDFromThumbprint()
                    .build();
        } catch (JOSEException e) {
            throw new IllegalStateException("Empreinte de la clé RSA impossible à calculer.", e);
        }
    }

    private static void requireStrength(BigInteger modulus) {
        int bits = modulus.bitLength();
        if (bits < MIN_BITS) {
            throw new IllegalStateException(
                    "Clé RSA de %d bits refusée : %d bits au minimum.".formatted(bits, MIN_BITS));
        }
    }

    private static InputStream stream(String pem) {
        if (pem == null || pem.isBlank()) {
            throw new IllegalStateException("Clé RSA absente : contenu PEM vide.");
        }
        return new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII));
    }
}
