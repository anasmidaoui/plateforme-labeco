package ma.labeco.identity.mfa;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** TOTP : vecteurs officiels de la RFC 6238 (annexe B), tolérance d'horloge, anti-rejeu. */
class TotpTest {

    /** Secrets de l'annexe B : « 12345678901234567890 » répété à la taille de chaque HMAC. */
    private static final byte[] SEED_SHA1 = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SEED_SHA256 = "12345678901234567890123456789012".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SEED_SHA512 =
            "1234567890123456789012345678901234567890123456789012345678901234".getBytes(StandardCharsets.US_ASCII);

    static Stream<Arguments> rfc6238() {
        return Stream.of(
                Arguments.of(59L, "94287082", "46119246", "90693936"),
                Arguments.of(1111111109L, "07081804", "68084774", "25091201"),
                Arguments.of(1111111111L, "14050471", "67062674", "99943326"),
                Arguments.of(1234567890L, "89005924", "91819424", "93441116"),
                Arguments.of(2000000000L, "69279037", "90698825", "38618901"),
                Arguments.of(20000000000L, "65353130", "77737706", "47863826"));
    }

    @ParameterizedTest(name = "T = {0}")
    @MethodSource("rfc6238")
    void vecteursOfficielsDeLaRfc6238(long time, String sha1, String sha256, String sha512) {
        Instant at = Instant.ofEpochSecond(time);
        Duration step = Duration.ofSeconds(30);
        Totp hmacSha1 = new Totp(step, 8, TimeBasedOneTimePasswordGenerator.TOTP_ALGORITHM_HMAC_SHA1);
        Totp hmacSha256 = new Totp(step, 8, TimeBasedOneTimePasswordGenerator.TOTP_ALGORITHM_HMAC_SHA256);
        Totp hmacSha512 = new Totp(step, 8, TimeBasedOneTimePasswordGenerator.TOTP_ALGORITHM_HMAC_SHA512);

        assertThat(hmacSha1.code(SEED_SHA1, hmacSha1.stepAt(at))).isEqualTo(sha1);
        assertThat(hmacSha256.code(SEED_SHA256, hmacSha256.stepAt(at))).isEqualTo(sha256);
        assertThat(hmacSha512.code(SEED_SHA512, hmacSha512.stepAt(at))).isEqualTo(sha512);
        // Et la vérification les reconnaît au bon pas.
        assertThat(hmacSha1.match(SEED_SHA1, sha1, at, -1)).hasValue(hmacSha1.stepAt(at));
    }

    @Test
    void reglagesDesApplicationsCourantes() {
        Totp totp = Totp.standard();
        assertThat(totp.digits()).isEqualTo(6);
        assertThat(totp.periodSeconds()).isEqualTo(30);
        assertThat(totp.otpauthAlgorithm()).isEqualTo("SHA1");
        // Les 6 derniers chiffres du vecteur SHA1 à T = 59 (même troncature, RFC 4226 §5.4).
        assertThat(totp.code(SEED_SHA1, 1)).isEqualTo("287082");
        assertThat(Totp.newSecret()).hasSize(20).isNotEqualTo(Totp.newSecret());
    }

    @Test
    void unPasDeToleranceDePartEtDAutreSeulement() {
        Totp totp = Totp.standard();
        Instant now = Instant.parse("2026-11-26T12:00:10Z");
        long current = totp.stepAt(now);

        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current), now, -1)).hasValue(current);
        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current - 1), now, -1)).hasValue(current - 1);
        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current + 1), now, -1)).hasValue(current + 1);
        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current - 2), now, -1)).isEmpty();
        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current + 2), now, -1)).isEmpty();
    }

    @Test
    void unPasDejaUtiliseOuPlusAncienNeSertPlus() {
        Totp totp = Totp.standard();
        Instant now = Instant.parse("2026-11-26T12:00:10Z");
        long current = totp.stepAt(now);
        String code = totp.code(SEED_SHA1, current);

        assertThat(totp.match(SEED_SHA1, code, now, current)).isEmpty();
        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current - 1), now, current)).isEmpty();
        assertThat(totp.match(SEED_SHA1, totp.code(SEED_SHA1, current + 1), now, current)).hasValue(current + 1);
    }

    @Test
    void saisieNormaliseeEtFormesInvalidesRefusees() {
        Totp totp = Totp.standard();
        Instant now = Instant.parse("2026-11-26T12:00:10Z");
        String code = totp.code(SEED_SHA1, totp.stepAt(now));

        assertThat(totp.match(SEED_SHA1, code.substring(0, 3) + " " + code.substring(3), now, -1)).isPresent();
        assertThat(totp.match(SEED_SHA1, code.substring(0, 3) + "-" + code.substring(3), now, -1)).isPresent();
        for (String wrong : new String[] {null, "", "12345", "1234567", "abcdef", code + "0"}) {
            assertThat(totp.match(SEED_SHA1, wrong, now, -1)).as(String.valueOf(wrong)).isEmpty();
        }
    }

    @Test
    void lienOtpauthCompatibleAvecLesApplications() {
        String uri = Totp.standard().otpauthUri("LabEco Console", "admin@labeco.example", SEED_SHA1);
        assertThat(uri).isEqualTo("otpauth://totp/LabEco%20Console:admin%40labeco.example"
                + "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=LabEco%20Console"
                + "&algorithm=SHA1&digits=6&period=30");
    }

    @Test
    void base32SelonLaRfc4648() {
        String[][] vectors = {{"", ""}, {"f", "MY"}, {"fo", "MZXQ"}, {"foo", "MZXW6"}, {"foob", "MZXW6YQ"},
                {"fooba", "MZXW6YTB"}, {"foobar", "MZXW6YTBOI"}};
        for (String[] vector : vectors) {
            byte[] raw = vector[0].getBytes(StandardCharsets.US_ASCII);
            assertThat(Base32.encode(raw)).isEqualTo(vector[1]);
            assertThat(Base32.decode(vector[1])).isEqualTo(raw);
        }
        assertThat(Base32.decode("mzxw 6ytb-oi==")).isEqualTo("foobar".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void secretAffichéParGroupesDeQuatre() {
        assertThat(MfaService.groupsOfFour("GEZDGNBVGY3TQOJQ")).isEqualTo("GEZD GNBV GY3T QOJQ");
    }
}
