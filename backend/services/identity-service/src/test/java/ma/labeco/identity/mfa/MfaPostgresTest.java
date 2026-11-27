package ma.labeco.identity.mfa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceCredentials;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.identity.application.AdminBootstrap;
import ma.labeco.identity.application.ResetMailer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * MFA de bout en bout, sur un VRAI PostgreSQL 16 (embedded-postgres, base
 * jetable, migrations Flyway jouées depuis zéro) et le contexte Spring complet
 * d'identity-service : API HTTP, chaînes de sécurité, transactions,
 * consommations atomiques, chiffrement en base, journaux.
 *
 * <p>L'horloge de l'application est pilotée par le test (codes TOTP de pas
 * connus, expirations) ; les codes sont calculés comme le ferait une
 * application d'authentification, à partir du secret reçu à la configuration.
 */
@SpringBootTest(properties = {
        "labeco.environment=test",
        "labeco.demo-data=false",
        "management.server.port=",
        "labeco.bootstrap-admin.email=premier.admin@labeco.example"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class MfaPostgresTest {

    /** Clés AES de TEST (v2 courante, v1 ancienne), générées pour ce test seulement. */
    private static final String KEY_V1 = "v1:" + randomKey();
    private static final String KEY_V2 = "v2:" + randomKey();
    private static final String PASSWORD = "Mot-de-passe-de-test-2026";
    private static final BCryptPasswordEncoder HASHER = new BCryptPasswordEncoder(4);
    private static final AtomicInteger ACCOUNTS = new AtomicInteger();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Totp TOTP = Totp.standard();

    private static final EmbeddedPostgres POSTGRES = startPostgres();

    /** Horloge de l'application : 10 min dans le passé, avancée par le test. */
    static final MutableClock CLOCK = new MutableClock(Instant.now().minus(Duration.ofMinutes(10)));

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcClient db;

    @MockitoBean
    private ResetMailer mailer;

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.builder().start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        registry.add("labeco.jwt.rsa.private-key-path", TokenFixtures::identityPrivateKeyFile);
        registry.add("labeco.mfa.encryption-keys", () -> KEY_V2 + "," + KEY_V1);
    }

    @AfterAll
    static void stop() throws IOException {
        POSTGRES.close();
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }

    // --- Outils ------------------------------------------------------------------

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;

        MutableClock(Instant start) {
            this.now = new AtomicReference<>(start);
        }

        void advance(Duration duration) {
            now.updateAndGet(instant -> instant.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    /** Nouvel administrateur, sans MFA (comme un administrateur d'avant le MFA). */
    private long newAdmin(String email) {
        return db.sql("""
                        INSERT INTO app_user (email, password_hash, first_name, last_name, role)
                        VALUES (:email, :hash, 'Nadia', 'Test', 'admin') RETURNING id
                        """)
                .param("email", email).param("hash", HASHER.encode(PASSWORD)).query(Long.class).single();
    }

    private String uniqueEmail(String prefix) {
        return prefix + "-" + ACCOUNTS.incrementAndGet() + "@labeco.example";
    }

    private JsonNode call(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        MvcResult result = mvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode parsed = body.isBlank() ? null : JSON.readTree(body);
        com.fasterxml.jackson.databind.node.ObjectNode node =
                parsed instanceof com.fasterxml.jackson.databind.node.ObjectNode object ? object : JSON.createObjectNode();
        if (parsed != null && node != parsed) {
            node.set("_body", parsed);
        }
        node.put("_status", result.getResponse().getStatus());
        return node;
    }

    private JsonNode postJson(String path, Map<String, ?> body) throws Exception {
        return call(post(path).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    private JsonNode postJson(String path, String token, Map<String, ?> body) throws Exception {
        return call(post(path).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    private JsonNode login(String email, String space) throws Exception {
        return postJson("/api/auth/login", Map.of("email", email, "password", PASSWORD, "space", space));
    }

    private String challenge(String email) throws Exception {
        JsonNode response = login(email, "console");
        assertThat(response.get("_status").asInt()).isEqualTo(200);
        return response.at("/mfa/challenge").asText();
    }

    /** Code de l'application d'authentification, au pas courant + décalage. */
    private static String code(String base32Secret, int offset) {
        return TOTP.code(Base32.decode(base32Secret), TOTP.stepAt(CLOCK.instant()) + offset);
    }

    /** Administrateur avec MFA actif : son secret, ses codes de récupération, sa session. */
    private record Enrolled(long id, String email, String secret, List<String> recoveryCodes, String token) {
    }

    private Enrolled enroll(String email) throws Exception {
        long id = newAdmin(email);
        String challenge = challenge(email);
        JsonNode setup = postJson("/api/auth/mfa/enrollment", Map.of("challenge", challenge));
        assertThat(setup.get("_status").asInt()).isEqualTo(200);
        String secret = setup.get("secret").asText().replace(" ", "");
        // Premier code : le pas PRÉCÉDENT (tolérance), pour laisser les pas suivants aux vérifications du test.
        JsonNode done = postJson("/api/auth/mfa/enrollment/confirm", Map.of("challenge", challenge, "code", code(secret, -1)));
        assertThat(done.get("_status").asInt()).as(done.toString()).isEqualTo(200);
        List<String> codes = new ArrayList<>();
        done.get("recoveryCodes").forEach(node -> codes.add(node.asText()));
        return new Enrolled(id, email, secret, codes, done.get("token").asText());
    }

    private static List<String> amr(String token) throws Exception {
        return SignedJWT.parse(token).getJWTClaimsSet().getStringListClaim("amr");
    }

    // --- Connexion ---------------------------------------------------------------

    @Test
    void unAdministrateurNeRecoitAucunJwtApresLeSeulMotDePasse() throws Exception {
        String email = uniqueEmail("sans-jwt");
        newAdmin(email);

        JsonNode response = login(email, "console");

        assertThat(response.get("_status").asInt()).isEqualTo(200);
        assertThat(response.has("token")).isFalse();
        assertThat(response.has("user")).isFalse();
        assertThat(response.at("/mfa/action").asText()).isEqualTo("enroll");
        String challenge = response.at("/mfa/challenge").asText();
        assertThat(challenge).hasSizeGreaterThanOrEqualTo(43);
        // L'étape n'ouvre aucune route : ni comme jeton Bearer, ni ailleurs.
        assertThat(call(get("/api/auth/me").header("Authorization", "Bearer " + challenge)).get("_status").asInt())
                .isEqualTo(401);
        assertThat(call(get("/api/identity/admin/admins").header("Authorization", "Bearer " + challenge))
                .get("_status").asInt()).isEqualTo(401);
        // Seule l'empreinte de l'étape est en base.
        assertThat(db.sql("SELECT count(*) FROM mfa_challenge WHERE token_hash = :t").param("t", challenge)
                .query(Integer.class).single()).isZero();
    }

    @Test
    void configurationPuisCodeTotpValideTermineLAuthentification() throws Exception {
        Enrolled admin = enroll(uniqueEmail("configure"));

        assertThat(amr(admin.token())).containsExactly("pwd", "otp", "mfa");
        assertThat(admin.recoveryCodes()).hasSize(10);
        JsonNode status = call(get("/api/auth/mfa").header("Authorization", "Bearer " + admin.token()));
        assertThat(status.get("enabled").asBoolean()).isTrue();
        assertThat(status.get("recoveryCodesRemaining").asInt()).isEqualTo(10);
        assertThat(status.toString()).doesNotContain(admin.secret());

        // Connexion suivante : étape « verify », plus jamais de QR code.
        String challenge = challenge(admin.email());
        assertThat(postJson("/api/auth/mfa/enrollment", Map.of("challenge", challenge)).get("_status").asInt())
                .isEqualTo(401);
        JsonNode session = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", code(admin.secret(), 0)));
        assertThat(session.get("_status").asInt()).isEqualTo(200);
        assertThat(amr(session.get("token").asText())).contains("mfa");
        assertThat(SignedJWT.parse(session.get("token").asText()).getJWTClaimsSet().getLongClaim("auth_time"))
                .isEqualTo(CLOCK.instant().getEpochSecond());
        assertThat(call(get("/api/identity/admin/admins").header("Authorization", "Bearer " + session.get("token").asText()))
                .get("_status").asInt()).isEqualTo(200);
    }

    @Test
    void codeIncorrectRefuseEtEssaisLimites() throws Exception {
        Enrolled admin = enroll(uniqueEmail("essais"));
        String challenge = challenge(admin.email());
        String wrong = code(admin.secret(), 0).equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 4; i++) {
            JsonNode refused = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", wrong));
            assertThat(refused.get("_status").asInt()).isEqualTo(401);
            assertThat(refused.get("code").asText()).isEqualTo("MFA_INVALID");
            assertThat(refused.has("token")).isFalse();
        }
        // 5e échec : le deuxième facteur du compte est verrouillé, l'étape est close.
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", wrong)).get("code").asText())
                .isEqualTo("MFA_INVALID");
        JsonNode afterLock = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", code(admin.secret(), 0)));
        assertThat(afterLock.get("_status").asInt()).isEqualTo(401);
        assertThat(afterLock.get("code").asText()).isEqualTo("MFA_CHALLENGE_INVALID");
        // Nouvelle étape (le mot de passe est juste) : verrou du deuxième facteur, 15 min.
        JsonNode locked = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "code", code(admin.secret(), 0)));
        assertThat(locked.get("_status").asInt()).isEqualTo(423);
        assertThat(locked.get("code").asText()).isEqualTo("MFA_LOCKED");
        assertThat(db.sql("SELECT count(*) FROM security_event WHERE user_id = :id AND event_type = 'MFA_LOCKED'")
                .param("id", admin.id()).query(Integer.class).single()).isEqualTo(1);
        // Le mot de passe, lui, n'est pas verrouillé : pas de blocage du compte entier.
        assertThat(db.sql("SELECT failed_attempts FROM app_user WHERE id = :id").param("id", admin.id())
                .query(Integer.class).single()).isZero();
    }

    @Test
    void etapeExpireeRefusee() throws Exception {
        Enrolled admin = enroll(uniqueEmail("expiree"));
        String challenge = challenge(admin.email());
        CLOCK.advance(Duration.ofMinutes(6));
        try {
            JsonNode refused = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", code(admin.secret(), 0)));
            assertThat(refused.get("_status").asInt()).isEqualTo(401);
            assertThat(refused.get("code").asText()).isEqualTo("MFA_CHALLENGE_INVALID");
        } finally {
            CLOCK.advance(Duration.ofMinutes(-6));
        }
    }

    @Test
    void etapeDejaUtiliseeEtCodeDejaConsommeRefuses() throws Exception {
        Enrolled admin = enroll(uniqueEmail("rejeu"));
        String challenge = challenge(admin.email());
        String code = code(admin.secret(), 0);
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", code)).get("_status").asInt())
                .isEqualTo(200);

        // Même étape, même code : déjà utilisée.
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", code)).get("code").asText())
                .isEqualTo("MFA_CHALLENGE_INVALID");
        // Nouvelle étape, MÊME code (toujours dans sa fenêtre de 30 s) : rejeu refusé.
        JsonNode replay = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()), "code", code));
        assertThat(replay.get("_status").asInt()).isEqualTo(401);
        assertThat(replay.get("code").asText()).isEqualTo("MFA_INVALID");
        // Un code plus ancien que le dernier accepté ne sert plus non plus.
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "code", code(admin.secret(), -1))).get("code").asText()).isEqualTo("MFA_INVALID");
        assertThat(db.sql("SELECT count(*) FROM security_event WHERE user_id = :id AND detail LIKE '%rejeu%'")
                .param("id", admin.id()).query(Integer.class).single()).isPositive();
    }

    @Test
    void codeDeRecuperationValableUneSeuleFois() throws Exception {
        Enrolled admin = enroll(uniqueEmail("recuperation"));
        String recovery = admin.recoveryCodes().get(3);

        JsonNode session = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "recoveryCode", recovery.toLowerCase()));
        assertThat(session.get("_status").asInt()).isEqualTo(200);
        assertThat(session.get("recoveryCodesRemaining").asInt()).isEqualTo(9);
        assertThat(amr(session.get("token").asText())).contains("mfa");

        JsonNode again = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()), "recoveryCode", recovery));
        assertThat(again.get("_status").asInt()).isEqualTo(401);
        assertThat(again.get("code").asText()).isEqualTo("MFA_INVALID");
        // Un code de récupération ne remplace JAMAIS le mot de passe : sans étape (donc sans mot de passe), rien.
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", "etape-inventee-0000000000000000000000000000",
                "recoveryCode", admin.recoveryCodes().get(4))).get("code").asText()).isEqualTo("MFA_CHALLENGE_INVALID");
        // Seules les empreintes sont stockées.
        List<String> stored = db.sql("SELECT code_hash FROM mfa_recovery_code WHERE user_id = :id")
                .param("id", admin.id()).query(String.class).list();
        assertThat(stored).hasSize(10).noneMatch(hash -> admin.recoveryCodes().stream()
                .anyMatch(code -> hash.contains(code.replace("-", ""))));
    }

    @Test
    void deuxValidationsSimultaneesNeConsommentPasLeMemeCode() throws Exception {
        Enrolled admin = enroll(uniqueEmail("concurrence"));
        // Même étape, même code, deux requêtes au même instant : une seule session.
        for (int round = 0; round < 3; round++) {
            if (round > 0) {
                CLOCK.advance(Duration.ofSeconds(30));
            }
            String challenge = challenge(admin.email());
            String code = code(admin.secret(), 0);
            List<Integer> statuses = race(2, () -> postJson("/api/auth/mfa/verify",
                    Map.of("challenge", challenge, "code", code)).get("_status").asInt());
            assertThat(statuses).as("tour " + round).containsExactlyInAnyOrder(200, 401);
        }
        // Même code de récupération, deux étapes différentes : une seule session.
        String first = challenge(admin.email());
        String second = challenge(admin.email());
        String recovery = admin.recoveryCodes().get(0);
        AtomicInteger turn = new AtomicInteger();
        List<Integer> statuses = race(2, () -> postJson("/api/auth/mfa/verify", Map.of(
                "challenge", turn.getAndIncrement() == 0 ? first : second, "recoveryCode", recovery)).get("_status").asInt());
        assertThat(statuses).containsExactlyInAnyOrder(200, 401);
        assertThat(db.sql("SELECT count(*) FROM mfa_recovery_code WHERE user_id = :id AND used_at IS NOT NULL")
                .param("id", admin.id()).query(Integer.class).single()).isEqualTo(1);
    }

    private interface Call {
        int run() throws Exception;
    }

    private static List<Integer> race(int threads, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return call.run();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    // --- Données et secrets ---------------------------------------------------------

    @Test
    void leSecretTotpEstChiffreEnBase(CapturedOutput output) throws Exception {
        Enrolled admin = enroll(uniqueEmail("chiffre"));
        byte[] raw = Base32.decode(admin.secret());
        Map<String, Object> row = db.sql("SELECT secret_ciphertext, secret_key_version FROM user_mfa WHERE user_id = :id")
                .param("id", admin.id()).query().singleRow();
        byte[] stored = (byte[]) row.get("secret_ciphertext");

        assertThat(row.get("secret_key_version")).isEqualTo(2);
        assertThat(stored).hasSize(48).isNotEqualTo(raw);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(new String(raw, StandardCharsets.ISO_8859_1));
        // Déchiffrable seulement avec la clé, pour CE compte.
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V2 + "," + KEY_V1);
        assertThat(cipher.open(admin.id(), new TotpSecretCipher.Sealed(2, stored))).isEqualTo(raw);
        // Ni secret, ni code de récupération, ni jeton dans les journaux.
        assertThat(output.getAll()).doesNotContain(admin.secret(), admin.token())
                .doesNotContain(admin.recoveryCodes().toArray(String[]::new))
                .doesNotContain(KEY_V1.substring(3), KEY_V2.substring(3), PASSWORD);
    }

    @Test
    void uneAncienneCleEstRechiffreeALaConnexion() throws Exception {
        Enrolled admin = enroll(uniqueEmail("rotation"));
        TotpSecretCipher cipher = TotpSecretCipher.parse(KEY_V2 + "," + KEY_V1);
        // Simule un secret encore chiffré par l'ancienne clé (v1).
        TotpSecretCipher v1 = TotpSecretCipher.parse(KEY_V1);
        TotpSecretCipher.Sealed old = v1.seal(admin.id(), Base32.decode(admin.secret()));
        db.sql("UPDATE user_mfa SET secret_ciphertext = :b, secret_key_version = 1 WHERE user_id = :id")
                .param("b", old.ciphertext()).param("id", admin.id()).update();

        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "code", code(admin.secret(), 0))).get("_status").asInt()).isEqualTo(200);
        Map<String, Object> row = db.sql("SELECT secret_ciphertext, secret_key_version FROM user_mfa WHERE user_id = :id")
                .param("id", admin.id()).query().singleRow();
        assertThat(row.get("secret_key_version")).isEqualTo(2);
        assertThat(cipher.open(admin.id(), new TotpSecretCipher.Sealed(2, (byte[]) row.get("secret_ciphertext"))))
                .isEqualTo(Base32.decode(admin.secret()));
    }

    // --- Comptes ------------------------------------------------------------------------

    @Test
    void laReinitialisationDuMotDePasseNeDesactivePasLeMfa() throws Exception {
        Enrolled admin = enroll(uniqueEmail("reset"));
        String pending = challenge(admin.email());

        db.sql("INSERT INTO password_reset_token (user_id, token_hash, expires_at) VALUES (:id, :h, now() + interval '10 minutes')")
                .param("id", admin.id()).param("h", ma.labeco.identity.domain.ResetTokens.hash("lien-de-test")).update();
        JsonNode reset = postJson("/api/auth/password-reset/confirm", Map.of("token", "lien-de-test",
                "password", PASSWORD));
        assertThat(reset.get("_status").asInt()).isEqualTo(204);
        assertThat(reset.has("token")).isFalse();

        // MFA toujours actif, codes intacts ; l'étape ouverte avant la réinitialisation ne sert plus.
        assertThat(db.sql("SELECT count(*) FROM user_mfa WHERE user_id = :id AND activated_at IS NOT NULL")
                .param("id", admin.id()).query(Integer.class).single()).isEqualTo(1);
        assertThat(db.sql("SELECT count(*) FROM mfa_recovery_code WHERE user_id = :id AND used_at IS NULL")
                .param("id", admin.id()).query(Integer.class).single()).isEqualTo(10);
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", pending, "code", code(admin.secret(), 0)))
                .get("code").asText()).isEqualTo("MFA_CHALLENGE_INVALID");
        // Toujours deux facteurs après le nouveau mot de passe.
        assertThat(login(admin.email(), "console").at("/mfa/action").asText()).isEqualTo("verify");
    }

    @Test
    void unAdministrateurSuspenduNeTerminePasSonAuthentification() throws Exception {
        Enrolled admin = enroll(uniqueEmail("suspendu"));
        String challenge = challenge(admin.email());
        db.sql("UPDATE app_user SET is_active = false WHERE id = :id").param("id", admin.id()).update();

        JsonNode refused = postJson("/api/auth/mfa/verify", Map.of("challenge", challenge, "code", code(admin.secret(), 0)));
        assertThat(refused.get("_status").asInt()).isEqualTo(403);
        assertThat(refused.get("code").asText()).isEqualTo("ACCOUNT_DISABLED");
        assertThat(refused.has("token")).isFalse();
    }

    @Test
    void lePremierAdministrateurConfigureSonMfa() throws Exception {
        // AdminBootstrap a créé le compte au démarrage (BOOTSTRAP_ADMIN_EMAIL) : administrateur,
        // mot de passe aléatoire inconnu, sans MFA, et un lien « choisir le mot de passe » envoyé.
        long id = db.sql("SELECT id FROM app_user WHERE email = 'premier.admin@labeco.example' AND role = 'admin'")
                .query(Long.class).single();
        assertThat(db.sql("SELECT count(*) FROM user_mfa WHERE user_id = :id").param("id", id)
                .query(Integer.class).single()).isZero();
        assertThat(db.sql("SELECT count(*) FROM password_reset_token WHERE user_id = :id").param("id", id)
                .query(Integer.class).single()).isPositive();
        // Le lien reçu par e-mail (jeton de test : le vrai n'existe qu'en clair dans l'e-mail).
        db.sql("INSERT INTO password_reset_token (user_id, token_hash, expires_at) VALUES (:id, :h, now() + interval '10 minutes')")
                .param("id", id).param("h", ma.labeco.identity.domain.ResetTokens.hash("lien-du-premier-admin")).update();
        assertThat(postJson("/api/auth/password-reset/confirm", Map.of("token", "lien-du-premier-admin",
                "password", PASSWORD)).get("_status").asInt()).isEqualTo(204);

        // Mot de passe choisi : la console exige d'abord la configuration du MFA.
        JsonNode step = login("premier.admin@labeco.example", "console");
        assertThat(step.at("/mfa/action").asText()).isEqualTo("enroll");
        assertThat(step.has("token")).isFalse();
        String challenge = step.at("/mfa/challenge").asText();
        JsonNode setup = postJson("/api/auth/mfa/enrollment", Map.of("challenge", challenge));
        assertThat(setup.get("otpauthUri").asText()).startsWith("otpauth://totp/").contains("issuer=");
        assertThat(setup.get("qrCode").asText()).startsWith("data:image/svg+xml;base64,");
        String secret = setup.get("secret").asText().replace(" ", "");
        JsonNode done = postJson("/api/auth/mfa/enrollment/confirm", Map.of("challenge", challenge, "code", code(secret, 0)));
        assertThat(done.get("_status").asInt()).isEqualTo(200);
        assertThat(amr(done.get("token").asText())).contains("mfa");
        assertThat(done.get("recoveryCodes")).hasSize(10);
        assertThat(AdminBootstrap.class).isNotNull();
    }

    @Test
    void unPremierCodeFauxNActivePasLeMfa() throws Exception {
        String email = uniqueEmail("activation");
        long id = newAdmin(email);
        String challenge = challenge(email);
        String secret = postJson("/api/auth/mfa/enrollment", Map.of("challenge", challenge)).get("secret").asText().replace(" ", "");
        String wrong = code(secret, 0).equals("123456") ? "654321" : "123456";

        assertThat(postJson("/api/auth/mfa/enrollment/confirm", Map.of("challenge", challenge, "code", wrong))
                .get("code").asText()).isEqualTo("MFA_INVALID");
        assertThat(db.sql("SELECT activated_at IS NULL FROM user_mfa WHERE user_id = :id").param("id", id)
                .query(Boolean.class).single()).isTrue();
    }

    @Test
    void lesClientsSeConnectentToujoursNormalement() throws Exception {
        long org = db.sql("INSERT INTO organization (name, slug, ice) VALUES ('Labo Test', :s, :ice) RETURNING id")
                .param("s", "labo-test-" + ACCOUNTS.incrementAndGet())
                .param("ice", String.format("%015d", ACCOUNTS.incrementAndGet()))
                .query(Long.class).single();
        String email = uniqueEmail("client");
        db.sql("""
                        INSERT INTO app_user (email, password_hash, first_name, last_name, role, organization_id, org_role)
                        VALUES (:e, :h, 'Karim', 'Client', 'client', :o, 'proprietaire')
                        """)
                .param("e", email).param("h", HASHER.encode(PASSWORD)).param("o", org).update();

        JsonNode session = login(email, "boutique");
        assertThat(session.get("_status").asInt()).isEqualTo(200);
        assertThat(session.has("mfa")).isFalse();
        assertThat(amr(session.get("token").asText())).containsExactly("pwd");
        assertThat(call(get("/api/auth/me").header("Authorization", "Bearer " + session.get("token").asText()))
                .get("_status").asInt()).isEqualTo(200);
    }

    @Test
    void lesJetonsDeServiceOauth2FonctionnentToujours() throws Exception {
        String basic = Base64.getEncoder().encodeToString(("catalog-service:"
                + ServiceCredentials.developmentSecret("catalog-service")).getBytes(StandardCharsets.UTF_8));
        MvcResult result = mvc.perform(post("/oauth2/token").header("Authorization", "Basic " + basic)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("grant_type=client_credentials&scope=pricing%3Aread")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String token = JSON.readTree(result.getResponse().getContentAsString()).get("access_token").asText();
        var claims = SignedJWT.parse(token).getJWTClaimsSet();
        assertThat(claims.getStringClaim("role")).isEqualTo("service");
        assertThat(claims.getAudience()).containsExactly("pricing-service");
        assertThat(claims.getClaim("amr")).isNull();
    }

    @Test
    void lesJwtAdministratifsSansPreuveMfaSontRefuses() throws Exception {
        for (TokenFixtures.Rejected rejected : TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build())) {
            assertThat(call(get("/api/identity/admin/admins").header("Authorization", "Bearer " + rejected.token()))
                    .get("_status").asInt()).as(rejected.reason()).isEqualTo(401);
        }
        String withoutMfa = TokenFixtures.sign(TokenFixtures.adminClaimsWithoutMfa());
        assertThat(call(get("/api/auth/mfa").header("Authorization", "Bearer " + withoutMfa)).get("_status").asInt())
                .isEqualTo(401);
        assertThat(call(get("/api/identity/admin/admins").header("Authorization", "Bearer "
                + TokenFixtures.sign(TokenFixtures.adminClaims()))).get("_status").asInt()).isEqualTo(200);
    }

    // --- Opérations sensibles ---------------------------------------------------------------

    @Test
    void regenererLesCodesExigeMotDePasseEtFacteur() throws Exception {
        Enrolled admin = enroll(uniqueEmail("regeneration"));

        JsonNode wrongPassword = postJson("/api/auth/mfa/recovery-codes", admin.token(),
                Map.of("password", "faux-mot-de-passe", "code", code(admin.secret(), 0)));
        assertThat(wrongPassword.get("_status").asInt()).isEqualTo(401);
        assertThat(wrongPassword.get("code").asText()).isEqualTo("REAUTH_FAILED");
        JsonNode noFactor = postJson("/api/auth/mfa/recovery-codes", admin.token(), Map.of("password", PASSWORD));
        assertThat(noFactor.get("code").asText()).isEqualTo("REAUTH_FAILED");

        JsonNode fresh = postJson("/api/auth/mfa/recovery-codes", admin.token(),
                Map.of("password", PASSWORD, "code", code(admin.secret(), 0)));
        assertThat(fresh.get("_status").asInt()).isEqualTo(200);
        assertThat(fresh.get("recoveryCodes")).hasSize(10);
        // L'ancienne série ne vaut plus rien.
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "recoveryCode", admin.recoveryCodes().get(0))).get("code").asText()).isEqualTo("MFA_INVALID");
    }

    @Test
    void remplacerLAppareil() throws Exception {
        Enrolled admin = enroll(uniqueEmail("appareil"));
        JsonNode setup = postJson("/api/auth/mfa/device", admin.token(),
                Map.of("password", PASSWORD, "code", code(admin.secret(), 0)));
        assertThat(setup.get("_status").asInt()).isEqualTo(200);
        String newSecret = setup.get("secret").asText().replace(" ", "");
        assertThat(newSecret).isNotEqualTo(admin.secret());

        // Tant que le nouvel appareil n'est pas confirmé, l'ancien reste le seul valable.
        JsonNode confirmed = postJson("/api/auth/mfa/device/confirm", admin.token(), Map.of("code", code(newSecret, 0)));
        assertThat(confirmed.get("_status").asInt()).as(confirmed.toString()).isEqualTo(200);
        CLOCK.advance(Duration.ofSeconds(30));
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "code", code(admin.secret(), 0))).get("code").asText()).isEqualTo("MFA_INVALID");
        assertThat(postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()),
                "code", code(newSecret, 0))).get("_status").asInt()).isEqualTo(200);
        assertThat(db.sql("SELECT count(*) FROM security_event WHERE user_id = :id AND event_type = 'DEVICE_REPLACED'")
                .param("id", admin.id()).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void reinitialisationExceptionnelleParUnAutreAdministrateur() throws Exception {
        Enrolled actor = enroll(uniqueEmail("auteur"));
        Enrolled target = enroll(uniqueEmail("cible"));
        String targetId = db.sql("SELECT public_id::text FROM app_user WHERE id = :id").param("id", target.id())
                .query(String.class).single();
        String actorId = db.sql("SELECT public_id::text FROM app_user WHERE id = :id").param("id", actor.id())
                .query(String.class).single();

        assertThat(postJson("/api/identity/admin/admins/" + actorId + "/mfa-reset", actor.token(), Map.of(
                "password", PASSWORD, "code", code(actor.secret(), 0), "reason", "Essai sur son propre compte"))
                .get("code").asText()).isEqualTo("SELF_RESET_FORBIDDEN");
        JsonNode reset = postJson("/api/identity/admin/admins/" + targetId + "/mfa-reset", actor.token(), Map.of(
                "password", PASSWORD, "code", code(actor.secret(), 1), "reason", "Ticket 4521 : telephone et codes perdus"));
        assertThat(reset.get("_status").asInt()).as(reset.toString()).isEqualTo(200);
        assertThat(reset.get("mfaEnabled").asBoolean()).isFalse();

        assertThat(db.sql("SELECT count(*) FROM user_mfa WHERE user_id = :id").param("id", target.id())
                .query(Integer.class).single()).isZero();
        assertThat(db.sql("SELECT count(*) FROM mfa_recovery_code WHERE user_id = :id").param("id", target.id())
                .query(Integer.class).single()).isZero();
        // L'ancien mot de passe ne sert plus : seul le lien envoyé à l'adresse du compte rouvre l'accès.
        assertThat(login(target.email(), "console").get("code").asText()).isEqualTo("INVALID_CREDENTIALS");
        verify(mailer, atLeastOnce()).sendResetLink(eq(target.email()), anyString(), anyString(), any());
        assertThat(db.sql("""
                        SELECT count(*) FROM security_event
                        WHERE user_id = :t AND actor_user_id = :a AND event_type = 'EXCEPTIONAL_RESET'
                          AND detail LIKE '%Ticket 4521%'
                        """).param("t", target.id()).param("a", actor.id()).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void lesDonneesDuJournalNeContiennentAucunSecret() throws Exception {
        Enrolled admin = enroll(uniqueEmail("journal"));
        postJson("/api/auth/mfa/verify", Map.of("challenge", challenge(admin.email()), "code", "000000"));
        List<String> details = db.sql("SELECT coalesce(detail, '') FROM security_event WHERE user_id = :id")
                .param("id", admin.id()).query(String.class).list();
        assertThat(details).isNotEmpty().noneMatch(detail -> detail.contains(admin.secret())
                || admin.recoveryCodes().stream().anyMatch(detail::contains) || detail.contains("000000"));
        assertThat(JwtKeys.AMR_MULTI_FACTOR).isEqualTo("mfa");
    }
}
