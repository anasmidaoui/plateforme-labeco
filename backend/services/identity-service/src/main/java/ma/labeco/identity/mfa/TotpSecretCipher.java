package ma.labeco.identity.mfa;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.security.DeploymentGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

/**
 * Chiffrement des secrets TOTP en base : AES-256-GCM (chiffrement authentifié).
 *
 * <ul>
 *   <li>Un nonce aléatoire de 96 bits par chiffrement (SecureRandom), stocké
 *       devant le chiffré : jamais deux chiffrements avec le même nonce.</li>
 *   <li>Étiquette d'authentification de 128 bits : un chiffré modifié, tronqué,
 *       ou chiffré sous une autre clé est refusé, pas déchiffré de travers.</li>
 *   <li>Données associées (AAD) = l'usage et le compte : le secret d'un compte,
 *       recopié sur la ligne d'un autre, ne se déchiffre pas.</li>
 *   <li>Clés versionnées (« v2:… », « v1:… ») : la première chiffre, toutes
 *       déchiffrent. Rotation : ajouter une version en tête, redémarrer
 *       (MfaKeyRotation rechiffre tout), puis retirer l'ancienne.</li>
 * </ul>
 * Pas de BCrypt : un haché ne se déchiffre pas, or identity-service doit
 * relire le secret pour calculer le code attendu.
 *
 * <p>Clés : MFA_ENCRYPTION_KEYS, lu dans un fichier (secret Docker
 * mfa_encryption_keys, MFA_ENCRYPTION_KEYS_FILE) monté dans identity-service
 * seul. Indépendantes des clés RSA des jetons. Jamais journalisées.
 */
public final class TotpSecretCipher {

    private static final Logger log = LoggerFactory.getLogger(TotpSecretCipher.class);

    /** Réglage, tel que l'exploitant le voit. */
    public static final String SETTING = "MFA_ENCRYPTION_KEYS (fichier MFA_ENCRYPTION_KEYS_FILE)";

    static final int KEY_BYTES = 32;
    static final int NONCE_BYTES = 12;
    static final int TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final Pattern ENTRY = Pattern.compile("v(\\d{1,6}):([A-Za-z0-9+/=_-]+)");

    /**
     * Clé de DÉVELOPPEMENT, publique (elle est dans ce fichier et dans
     * docker/dev-secrets) : acceptée en development et en test seulement.
     */
    static final String DEVELOPMENT_KEYS = "v1:" + Base64.getEncoder().encodeToString(
            "labeco-dev-only-mfa-key-public!!".getBytes(StandardCharsets.US_ASCII));

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<Integer, SecretKey> keys;
    private final int currentVersion;

    /** Secret chiffré, avec la version de la clé qui l'a chiffré. */
    public record Sealed(int keyVersion, byte[] ciphertext) {
    }

    private TotpSecretCipher(Map<Integer, SecretKey> keys, int currentVersion) {
        this.keys = keys;
        this.currentVersion = currentVersion;
    }

    /**
     * Clés de la configuration. Absentes : clé de développement en development
     * et en test, refus de démarrer ailleurs. Hors development et test, la clé
     * de développement est refusée elle aussi.
     */
    public static TotpSecretCipher fromConfiguration(String configured, Environment environment) {
        if (configured == null || configured.isBlank()) {
            DeploymentGuard.requireDevelopmentOrTest(environment, SETTING + " n'est pas defini : sans lui, "
                    + "les secrets TOTP des administrateurs ne peuvent pas etre chiffres");
            log.warn("MFA : cle de chiffrement de DEVELOPPEMENT (publique), toleree en development et en test seulement.");
            return parse(DEVELOPMENT_KEYS);
        }
        TotpSecretCipher cipher = parse(configured);
        byte[] development = parse(DEVELOPMENT_KEYS).keys.get(1).getEncoded();
        for (SecretKey key : cipher.keys.values()) {
            if (MessageDigest.isEqual(key.getEncoded(), development)) {
                DeploymentGuard.requireDevelopmentOrTest(environment,
                        SETTING + " contient la cle de developpement, publique");
            }
        }
        return cipher;
    }

    /**
     * « v2:BASE64, v1:BASE64 » (virgules, espaces ou lignes) : 32 octets par
     * clé, versions distinctes ; la première est la clé courante. Les messages
     * ne citent jamais une clé.
     */
    public static TotpSecretCipher parse(String configured) {
        Map<Integer, SecretKey> keys = new LinkedHashMap<>();
        Integer current = null;
        for (String entry : configured.trim().split("[\\s,]+")) {
            Matcher matcher = ENTRY.matcher(entry);
            if (!matcher.matches()) {
                throw new IllegalStateException(SETTING + " : chaque cle s'ecrit v<numero>:<base64 de 32 octets>.");
            }
            int version = Integer.parseInt(matcher.group(1));
            byte[] key = decode(matcher.group(2), version);
            if (key.length != KEY_BYTES) {
                throw new IllegalStateException(SETTING + " : la cle v" + version + " ne fait pas 32 octets (AES-256).");
            }
            if (keys.putIfAbsent(version, new SecretKeySpec(key, "AES")) != null) {
                throw new IllegalStateException(SETTING + " : version v" + version + " en double.");
            }
            Arrays.fill(key, (byte) 0);
            if (current == null) {
                current = version;
            }
        }
        if (current == null) {
            throw new IllegalStateException(SETTING + " ne contient aucune cle.");
        }
        return new TotpSecretCipher(Map.copyOf(keys), current);
    }

    private static byte[] decode(String text, int version) {
        try {
            return text.contains("-") || text.contains("_")
                    ? Base64.getUrlDecoder().decode(text)
                    : Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(SETTING + " : la cle v" + version + " n'est pas du base64.");
        }
    }

    public int currentVersion() {
        return currentVersion;
    }

    public boolean isCurrent(int version) {
        return version == currentVersion;
    }

    public Sealed seal(long userId, byte[] secret) {
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(currentVersion), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad(userId, currentVersion));
            byte[] encrypted = cipher.doFinal(secret);
            return new Sealed(currentVersion, ByteBuffer.allocate(NONCE_BYTES + encrypted.length)
                    .put(nonce).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement AES-GCM impossible", e);
        }
    }

    /** @throws IllegalStateException clé inconnue, ou chiffré altéré / d'un autre compte (sans détail) */
    public byte[] open(long userId, Sealed sealed) {
        SecretKey key = keys.get(sealed.keyVersion());
        if (key == null) {
            throw new IllegalStateException("Secret TOTP chiffre par la cle v" + sealed.keyVersion()
                    + ", absente de " + SETTING + ".");
        }
        byte[] data = sealed.ciphertext();
        if (data == null || data.length < NONCE_BYTES + TAG_BITS / 8) {
            throw new IllegalStateException("Secret TOTP chiffre illisible.");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, data, 0, NONCE_BYTES));
            cipher.updateAAD(aad(userId, sealed.keyVersion()));
            return cipher.doFinal(data, NONCE_BYTES, data.length - NONCE_BYTES);
        } catch (GeneralSecurityException e) {
            // Étiquette invalide : chiffré modifié, autre compte, autre clé.
            throw new IllegalStateException("Secret TOTP chiffre invalide (authentification AES-GCM refusee).");
        }
    }

    /** Usage, compte et version de clé, liés au chiffré. */
    private static byte[] aad(long userId, int version) {
        return ("labeco-mfa-totp|user=" + userId + "|key=v" + version).getBytes(StandardCharsets.UTF_8);
    }

    /** Jamais les clés : un toString() journalisé par erreur ne révèle rien. */
    @Override
    public String toString() {
        return "TotpSecretCipher[versions=" + keys.keySet() + ", courante=v" + currentVersion + "]";
    }
}
