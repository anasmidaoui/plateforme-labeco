package ma.labeco.identity.mfa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import ma.labeco.identity.mfa.TotpSecretCipher.Sealed;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** AES-256-GCM des secrets TOTP : nonce unique, authentification, compte lié, rotation, garde de production. */
class TotpSecretCipherTest {

    /** Clés de TEST générées pour le test, jamais celles d'un déploiement. */
    private static final String KEY_V1 = "v1:" + randomKey();
    private static final String KEY_V2 = "v2:" + randomKey();
    private static final byte[] SECRET = Totp.newSecret();

    static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private static MockEnvironment environment(String name) {
        return new MockEnvironment().withProperty("labeco.environment", name);
    }

    @Test
    void chiffreEtDechiffre() {
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V1);
        Sealed sealed = cipher.seal(42, SECRET);

        assertThat(sealed.keyVersion()).isEqualTo(1);
        // nonce (12) + secret (20) + étiquette (16)
        assertThat(sealed.ciphertext()).hasSize(48);
        assertThat(cipher.open(42, sealed)).isEqualTo(SECRET);
    }

    @Test
    void unNonceNeufAChaqueChiffrement() {
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V1);
        byte[] first = cipher.seal(42, SECRET).ciphertext();
        byte[] second = cipher.seal(42, SECRET).ciphertext();

        assertThat(first).isNotEqualTo(second);
        assertThat(java.util.Arrays.copyOf(first, 12)).isNotEqualTo(java.util.Arrays.copyOf(second, 12));
    }

    @Test
    void leChiffreNeContientPasLeSecret() {
        byte[] sealed = TotpSecretCipher.parse(KEY_V1).seal(42, SECRET).ciphertext();
        assertThat(indexOf(sealed, SECRET)).isEqualTo(-1);
        assertThat(new String(sealed, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain(Base32.encode(SECRET));
    }

    @Test
    void unChiffreModifieEstRefuse() {
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V1);
        Sealed sealed = cipher.seal(42, SECRET);
        for (int position : new int[] {0, 11, 12, 30, 47}) {
            byte[] tampered = sealed.ciphertext().clone();
            tampered[position] ^= 1;
            assertThatThrownBy(() -> cipher.open(42, new Sealed(1, tampered))).as("octet " + position)
                    .isInstanceOf(IllegalStateException.class).hasMessageNotContaining(Base32.encode(SECRET));
        }
        assertThatThrownBy(() -> cipher.open(42, new Sealed(1, java.util.Arrays.copyOf(sealed.ciphertext(), 20))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void leSecretDUnCompteNeSeDechiffrePasPourUnAutre() {
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V1);
        Sealed sealed = cipher.seal(42, SECRET);
        assertThatThrownBy(() -> cipher.open(43, sealed)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rotationLaPremiereCleChiffreToutesDechiffrent() {
        Sealed old = TotpSecretCipher.parse(KEY_V1).seal(42, SECRET);
        TotpSecretCipher rotated = TotpSecretCipher.parse(KEY_V2 + ", " + KEY_V1);

        assertThat(rotated.currentVersion()).isEqualTo(2);
        assertThat(rotated.open(42, old)).isEqualTo(SECRET);
        Sealed resealed = rotated.seal(42, rotated.open(42, old));
        assertThat(resealed.keyVersion()).isEqualTo(2);
        // L'ancienne clé retirée : un secret encore en v1 est refusé, sans rien deviner.
        assertThatThrownBy(() -> TotpSecretCipher.parse(KEY_V2).open(42, old))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("v1");
        assertThat(TotpSecretCipher.parse(KEY_V2).open(42, resealed)).isEqualTo(SECRET);
    }

    @Test
    void clesMalFormeesRefuseesSansCiterDeCle() {
        String shortKey = "v1:" + Base64.getEncoder().encodeToString(new byte[16]);
        for (String configured : List.of(shortKey, "v1:pas-du-base64!", "sans-version", KEY_V1 + "," + KEY_V1.replace("v1", "v1"),
                "v1:" + Base64.getEncoder().encodeToString(new byte[32]) + " " + KEY_V1)) {
            assertThatThrownBy(() -> TotpSecretCipher.parse(configured)).as(configured)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageNotContaining(KEY_V1.substring(3));
        }
    }

    @Test
    void cleAbsenteToleréeEnDeveloppementSeulement() {
        assertThat(TotpSecretCipher.fromConfiguration("", environment("development")).currentVersion()).isEqualTo(1);
        assertThat(TotpSecretCipher.fromConfiguration(null, environment("test")).currentVersion()).isEqualTo(1);
        for (String name : new String[] {"production", "recette"}) {
            assertThatThrownBy(() -> TotpSecretCipher.fromConfiguration("", environment(name)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("MFA_ENCRYPTION_KEYS");
        }
    }

    @Test
    void cleDeDeveloppementRefuseeEnProduction() {
        assertThatThrownBy(() -> TotpSecretCipher.fromConfiguration(TotpSecretCipher.DEVELOPMENT_KEYS,
                environment("production"))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cle de developpement");
        assertThatThrownBy(() -> TotpSecretCipher.fromConfiguration(KEY_V2 + "," + TotpSecretCipher.DEVELOPMENT_KEYS,
                environment("production"))).isInstanceOf(IllegalStateException.class);
        assertThat(TotpSecretCipher.fromConfiguration(KEY_V1, environment("production")).currentVersion()).isEqualTo(1);
    }

    @Test
    void leToStringNeReveleAucuneCle() {
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V2 + "," + KEY_V1);
        assertThat(cipher.toString()).contains("v2").doesNotContain(KEY_V1.substring(3), KEY_V2.substring(3));
    }

    @Test
    void codesDeRecuperation() {
        List<String> codes = RecoveryCodes.generate();
        assertThat(codes).hasSize(10).doesNotHaveDuplicates()
                .allMatch(code -> code.matches("[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){3}"));
        String code = codes.get(0);
        // Saisie souple : minuscules, sans tirets, O pour 0, I ou L pour 1.
        String typed = code.toLowerCase().replace("-", "").replace('0', 'o').replace('1', 'l');
        assertThat(RecoveryCodes.normalize(typed)).isEqualTo(code.replace("-", ""));
        assertThat(RecoveryCodes.hash(7, typed)).isEqualTo(RecoveryCodes.hash(7, code)).hasSize(64)
                .doesNotContain(code.replace("-", ""));
        // Même code, autre compte : autre empreinte.
        assertThat(RecoveryCodes.hash(8, code)).isNotEqualTo(RecoveryCodes.hash(7, code));
        assertThat(RecoveryCodes.normalize("ABCD-EFGH")).isEmpty();
        assertThat(RecoveryCodes.normalize("UUUU-UUUU-UUUU-UUUU")).isEmpty();
    }

    @Test
    void qrCodeEnSvg() {
        String uri = QrCodes.svgDataUri("otpauth://totp/LabEco:a%40b.example?secret=GEZDGNBV&issuer=LabEco");
        assertThat(uri).startsWith("data:image/svg+xml;base64,");
        String svg = new String(Base64.getDecoder().decode(uri.substring(uri.indexOf(',') + 1)),
                java.nio.charset.StandardCharsets.UTF_8);
        assertThat(svg).startsWith("<svg").contains("<path").doesNotContain("<script");
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
