package ma.labeco.identity.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Jetons des liens « mot de passe oublie ».
 *
 * <p>Seul le hache est stocke : une fuite de la base ne donne aucun lien
 * utilisable. SHA-256 suffit (pas besoin de BCrypt) : le jeton est aleatoire
 * sur 256 bits, rien a deviner par dictionnaire.
 */
public final class ResetTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private ResetTokens() {
    }

    /** 32 octets aleatoires, en base64 « URL » : il se colle tel quel dans un lien. */
    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 est garanti par toute JVM", e);
        }
    }
}
