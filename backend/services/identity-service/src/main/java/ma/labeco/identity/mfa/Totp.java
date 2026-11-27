package ma.labeco.identity.mfa;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.OptionalLong;
import javax.crypto.spec.SecretKeySpec;

/**
 * Codes TOTP (RFC 6238), calculés par la bibliothèque java-otp — l'algorithme
 * HOTP/TOTP (HMAC, troncature dynamique) n'est pas réécrit ici.
 *
 * <p>Réglages des applications d'authentification courantes (Google
 * Authenticator, Microsoft Authenticator, Aegis, FreeOTP…) : HMAC-SHA1,
 * 6 chiffres, pas de 30 s, secret de 160 bits (RFC 4226 §4). SHA-256 et
 * SHA-512 ne sont pas compris par toutes : SHA1 reste la valeur sûre pour un
 * HMAC (les attaques par collision de SHA-1 ne s'appliquent pas à HMAC).
 *
 * <p>Ce que cette classe ajoute à la bibliothèque : la tolérance d'horloge
 * (un pas avant, un pas après), le refus d'un pas déjà utilisé (anti-rejeu),
 * et une comparaison en temps constant.
 */
public final class Totp {

    /** Taille du secret partagé : 160 bits, celle de la sortie de HMAC-SHA1. */
    public static final int SECRET_BYTES = 20;

    /** Un pas de part et d'autre : ±30 s de décalage d'horloge, et le temps de taper le code. */
    public static final int WINDOW = 1;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Duration step;
    private final int digits;
    private final String algorithm;

    public Totp(Duration step, int digits, String algorithm) {
        this.step = step;
        this.digits = digits;
        this.algorithm = algorithm;
    }

    /** Réglages LabEco : SHA1, 6 chiffres, 30 s. */
    public static Totp standard() {
        return new Totp(Duration.ofSeconds(30), 6, TimeBasedOneTimePasswordGenerator.TOTP_ALGORITHM_HMAC_SHA1);
    }

    public int digits() {
        return digits;
    }

    public long periodSeconds() {
        return step.getSeconds();
    }

    /** Nom de l'algorithme dans un lien otpauth:// (SHA1, SHA256, SHA512). */
    public String otpauthAlgorithm() {
        return algorithm.replace("Hmac", "").toUpperCase(Locale.ROOT);
    }

    /** Secret aléatoire (SecureRandom), 160 bits. */
    public static byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    /** Numéro du pas de temps : secondes Unix / 30, arrondi vers le bas (RFC 6238 §4.2). */
    public long stepAt(Instant instant) {
        return Math.floorDiv(instant.getEpochSecond(), step.getSeconds());
    }

    /** Code du pas donné, avec ses zéros de tête (« 004521 »). */
    public String code(byte[] secret, long stepNumber) {
        try {
            // Un générateur par appel : rien de partagé entre requêtes simultanées.
            TimeBasedOneTimePasswordGenerator generator = new TimeBasedOneTimePasswordGenerator(step, digits, algorithm);
            return generator.generateOneTimePasswordString(new SecretKeySpec(secret, algorithm),
                    Instant.ofEpochSecond(stepNumber * step.getSeconds()), Locale.ROOT);
        } catch (InvalidKeyException e) {
            throw new IllegalStateException("Secret TOTP inutilisable", e);
        }
    }

    /**
     * Pas auquel correspond le code saisi, parmi le pas courant et ses voisins
     * ({@link #WINDOW}), en excluant tout pas inférieur ou égal à
     * {@code lastUsedStep} : un code déjà accepté, ou plus ancien, ne sert plus.
     * Tous les pas candidats sont comparés, en temps constant.
     */
    public OptionalLong match(byte[] secret, String submitted, Instant now, long lastUsedStep) {
        String code = normalize(submitted);
        if (code.length() != digits) {
            return OptionalLong.empty();
        }
        byte[] expected = code.getBytes(StandardCharsets.US_ASCII);
        long current = stepAt(now);
        long found = -1;
        for (long candidate = current - WINDOW; candidate <= current + WINDOW; candidate++) {
            boolean equal = MessageDigest.isEqual(code(secret, candidate).getBytes(StandardCharsets.US_ASCII), expected);
            if (equal && candidate > lastUsedStep && found < 0) {
                found = candidate;
            }
        }
        return found < 0 ? OptionalLong.empty() : OptionalLong.of(found);
    }

    /** Chiffres seulement : « 123 456 » et « 123-456 » sont acceptés. */
    static String normalize(String submitted) {
        if (submitted == null) {
            return "";
        }
        String digitsOnly = submitted.replaceAll("[\\s-]", "");
        return digitsOnly.matches("\\d{1,10}") ? digitsOnly : "";
    }

    /**
     * Lien de configuration, contenu du QR code (format « Key Uri » de Google
     * Authenticator, compris par les autres applications).
     */
    public String otpauthUri(String issuer, String account, byte[] secret) {
        String label = UriText.encode(issuer) + ":" + UriText.encode(account);
        return "otpauth://totp/" + label
                + "?secret=" + Base32.encode(secret)
                + "&issuer=" + UriText.encode(issuer)
                + "&algorithm=" + otpauthAlgorithm()
                + "&digits=" + digits
                + "&period=" + step.getSeconds();
    }

    /** Encodage d'URI (%20 pour l'espace, pas « + » : les applications l'affichent tel quel). */
    static final class UriText {
        private UriText() {
        }

        static String encode(String text) {
            return java.net.URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
        }
    }
}
