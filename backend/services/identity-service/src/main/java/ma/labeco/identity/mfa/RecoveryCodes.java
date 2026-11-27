package ma.labeco.identity.mfa;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Codes de récupération : un administrateur qui a perdu son application
 * d'authentification s'en sert UNE fois chacun, APRÈS son mot de passe — jamais
 * à sa place.
 *
 * <p>16 caractères tirés par SecureRandom dans l'alphabet de 32 signes de
 * Crockford (sans I, L, O ni U : rien à confondre avec 1 ou 0) : 80 bits
 * d'entropie, affichés en 4 groupes (« K7PM-3XQD-9HTR-WC2B »). À la saisie,
 * O vaut 0, I et L valent 1.
 *
 * <p>Seul un haché est stocké. SHA-256 suffit (comme pour les liens de
 * réinitialisation) : 2^80 possibilités ne se parcourent pas, un haché lent
 * n'apporterait rien et empêcherait la consommation atomique par recherche du
 * haché. Le compte entre dans le haché : un même code n'a pas la même empreinte
 * d'un compte à l'autre.
 */
public final class RecoveryCodes {

    public static final int COUNT = 10;
    static final int LENGTH = 16;

    /** Base32 de Crockford : 32 signes, tirage uniforme (nextInt(32)), sans biais. */
    static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

    private static final SecureRandom RANDOM = new SecureRandom();

    private RecoveryCodes() {
    }

    /** {@value #COUNT} codes neufs, en clair : à montrer une fois, puis à oublier. */
    public static List<String> generate() {
        List<String> codes = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            codes.add(newCode());
        }
        return codes;
    }

    static String newCode() {
        StringBuilder code = new StringBuilder(LENGTH + 3);
        for (int i = 0; i < LENGTH; i++) {
            if (i > 0 && i % 4 == 0) {
                code.append('-');
            }
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }

    /** Majuscules, sans espaces ni tirets ; vide si ce n'est pas la forme d'un code. */
    public static String normalize(String submitted) {
        if (submitted == null) {
            return "";
        }
        String clean = submitted.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT)
                .replace('O', '0').replace('I', '1').replace('L', '1');
        return clean.length() == LENGTH && clean.chars().allMatch(c -> ALPHABET.indexOf(c) >= 0) ? clean : "";
    }

    /** Empreinte stockée : SHA-256 de l'usage, du compte et du code normalisé. */
    public static String hash(long userId, String code) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    ("labeco-mfa-recovery|" + userId + "|" + normalize(code)).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 est garanti par toute JVM", e);
        }
    }
}
