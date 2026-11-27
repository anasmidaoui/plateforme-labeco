package ma.labeco.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.math.BigDecimal;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.AuthDtos.RegisterRequest;
import ma.labeco.identity.api.dto.AuthDtos.SessionView;
import ma.labeco.identity.api.dto.MfaDtos.LoginResponse;
import ma.labeco.identity.api.dto.MfaDtos.MfaStep;
import ma.labeco.identity.mfa.MfaService;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.JwtProperties;
import ma.labeco.common.security.RsaKeys;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.identity.domain.LoginLock;
import ma.labeco.identity.domain.LoginSpace;
import ma.labeco.identity.domain.ResetTokens;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.AccountRepository.Account;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-06T10:00:00Z");

    /** Cout BCrypt minimal : le test verifie la logique, pas la resistance du hache. */
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(4);
    private final String hash = passwords.encode("bon-mot-de-passe");
    private AccountRepository accounts;
    private ResetMailer mailer;
    private MfaService mfa;
    private AuthService auth;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountRepository.class);
        mailer = mock(ResetMailer.class);
        JwtProperties jwt = new JwtProperties(Duration.ofHours(8), null);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        // Clé RSA de test d'identity-service : les sessions sont signées en RS256.
        TokenService tokens = new TokenService(
                JwtKeys.encoder(RsaKeys.signingKey((RSAPrivateKey) TokenFixtures.IDENTITY_KEYS.getPrivate())),
                jwt, clock);
        // Runnable::run : l'e-mail « de fond » part tout de suite, le test peut le verifier.
        mfa = mock(MfaService.class);
        auth = new AuthService(accounts, passwords, tokens, clock, mailer, Runnable::run, "http://localhost:8080/",
                mfa);
    }

    private Account account(int failedAttempts, Instant lockedUntil, boolean active) {
        return new Account(42L, UUID.randomUUID(), "salma@almadina.ma", hash, "Salma", "El Amrani",
                "+212 6 61 24 88 10", "Responsable achats", "client", 1L, active, failedAttempts, lockedUntil,
                "Laboratoire Al Madina Analyses", "001842697000054", "Laboratoire d'analyses médicales",
                "Casablanca", new BigDecimal("250000"), null, "active", 30);
    }

    private Account admin() {
        return new Account(7L, UUID.randomUUID(), "admin@labeco.ma", hash, "Yassine", "Benali",
                "+212 5 37 00 11 22", "Hub Opérations Casablanca", "admin", null, true, 0, null,
                null, null, null, null, null, null, null, null);
    }

    private String codeOf(Runnable call) {
        try {
            call.run();
        } catch (BusinessException e) {
            return e.getCode();
        }
        throw new AssertionError("une BusinessException etait attendue");
    }

    @Test
    void ouvreUneSessionAvecLeBonMotDePasseEtRemetLeCompteurAZero() {
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(3, null, true)));

        SessionView session = auth.login("  Salma@AlMadina.ma ", "bon-mot-de-passe");

        assertThat(session.token()).isNotBlank();
        assertThat(session.expiresAt()).isEqualTo(NOW.plus(Duration.ofHours(8)).toEpochMilli());
        assertThat(session.user().company()).isEqualTo("Laboratoire Al Madina Analyses");
        assertThat(session.user().accountManager()).isEqualTo("En cours d'attribution");
        verify(accounts).recordSuccessfulLogin(42L);
    }

    @Test
    void laConnexionDelivreUneSessionRs256SigneeParIdentityAvecLesClaimsDuCompte() throws Exception {
        Account salma = account(0, null, true);
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(salma));

        SignedJWT session = SignedJWT.parse(auth.login("salma@almadina.ma", "bon-mot-de-passe").token());

        assertThat(session.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        assertThat(session.getHeader().getKeyID())
                .isEqualTo(RsaKeys.verificationKey((RSAPublicKey) TokenFixtures.IDENTITY_KEYS.getPublic()).getKeyID());
        // Signature vérifiable avec la seule clé publique.
        assertThat(session.verify(new RSASSAVerifier((RSAPublicKey) TokenFixtures.IDENTITY_KEYS.getPublic())))
                .isTrue();
        assertThat(session.getJWTClaimsSet().getSubject()).isEqualTo(salma.publicId().toString());
        assertThat(session.getJWTClaimsSet().getStringClaim(JwtKeys.ROLE_CLAIM)).isEqualTo("client");
        assertThat(session.getJWTClaimsSet().getLongClaim(JwtKeys.ORG_CLAIM)).isEqualTo(1L);
        assertThat(session.getJWTClaimsSet().getAudience()).containsExactly(JwtKeys.SESSION_AUDIENCE);
    }

    @Test
    void memeReponsePourUnEmailInconnuEtUnMauvaisMotDePasse() {
        when(accounts.findByEmail(anyString())).thenReturn(Optional.empty());
        assertThat(codeOf(() -> auth.login("inconnu@labo.ma", "x"))).isEqualTo("INVALID_CREDENTIALS");

        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, null, true)));
        assertThat(codeOf(() -> auth.login("salma@almadina.ma", "faux"))).isEqualTo("INVALID_CREDENTIALS");
        verify(accounts).recordFailedLogin(42L, 1, null);
    }

    @Test
    void leCinquiemeEchecVerrouilleLeCompte() {
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(4, null, true)));

        assertThatThrownBy(() -> auth.login("salma@almadina.ma", "faux"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Réessayez dans 15 min");
        verify(accounts).recordFailedLogin(42L, 0, NOW.plus(LoginLock.LOCK_DURATION));
    }

    @Test
    void unCompteVerrouilleRefuseMemeLeBonMotDePasse() {
        Instant until = NOW.plus(Duration.ofMinutes(10));
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, until, true)));

        assertThat(codeOf(() -> auth.login("salma@almadina.ma", "bon-mot-de-passe"))).isEqualTo("ACCOUNT_LOCKED");
        verify(accounts, never()).recordSuccessfulLogin(anyLong());
        verify(accounts, never()).recordFailedLogin(anyLong(), anyInt(), any());
    }

    @Test
    void unCompteDesactiveNeSOuvrePas() {
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, null, false)));

        assertThat(codeOf(() -> auth.login("salma@almadina.ma", "bon-mot-de-passe"))).isEqualTo("ACCOUNT_DISABLED");
        verify(accounts, never()).recordSuccessfulLogin(anyLong());
    }

    @Test
    void unAdministrateurNeSeConnectePasSurLaBoutique() {
        when(accounts.findByEmail("admin@labeco.ma")).thenReturn(Optional.of(admin()));

        assertThat(codeOf(() -> auth.login("admin@labeco.ma", "bon-mot-de-passe", LoginSpace.BOUTIQUE)))
                .isEqualTo("WRONG_SPACE");
        // Le bon mot de passe n'est pas un echec : le compteur ne bouge pas.
        verify(accounts, never()).recordFailedLogin(anyLong(), anyInt(), any());
        verify(accounts, never()).recordSuccessfulLogin(anyLong());
    }

    @Test
    void unClientNeSeConnectePasSurLaConsole() {
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, null, true)));

        assertThat(codeOf(() -> auth.login("salma@almadina.ma", "bon-mot-de-passe", LoginSpace.CONSOLE)))
                .isEqualTo("WRONG_SPACE");
    }

    @Test
    void unMauvaisMotDePasseNeRevelePasQueLeCompteEstAdministrateur() {
        when(accounts.findByEmail("admin@labeco.ma")).thenReturn(Optional.of(admin()));

        assertThat(codeOf(() -> auth.login("admin@labeco.ma", "faux", LoginSpace.BOUTIQUE)))
                .isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void unAdministrateurNeRecoitAucunJetonApresLeSeulMotDePasse() {
        Account admin = admin();
        when(accounts.findByEmail("admin@labeco.ma")).thenReturn(Optional.of(admin));
        LoginResponse step = LoginResponse.secondFactor(new MfaStep("etape-opaque", "verify", 1L));
        when(mfa.beginSecondFactor(admin)).thenReturn(step);

        LoginResponse response = auth.login("admin@labeco.ma", "bon-mot-de-passe", LoginSpace.CONSOLE);

        // Ni jeton, ni profil : seulement l'étape MFA.
        assertThat(response.token()).isNull();
        assertThat(response.user()).isNull();
        assertThat(response.mfa().action()).isEqualTo("verify");
        assertThatThrownBy(response::toSession).isInstanceOf(IllegalStateException.class);
        // Le compteur d'échecs du mot de passe repart de zéro, mais la connexion n'est pas enregistrée.
        verify(accounts).clearFailedLogins(7L);
        verify(accounts, never()).recordSuccessfulLogin(anyLong());
    }

    @Test
    void unAdministrateurDesactiveNObtientPasDEtapeMfa() {
        Account disabled = new Account(7L, UUID.randomUUID(), "admin@labeco.ma", hash, "Yassine", "Benali",
                null, null, "admin", null, false, 0, null, null, null, null, null, null, null, null, null);
        when(accounts.findByEmail("admin@labeco.ma")).thenReturn(Optional.of(disabled));

        assertThat(codeOf(() -> auth.login("admin@labeco.ma", "bon-mot-de-passe", LoginSpace.CONSOLE)))
                .isEqualTo("ACCOUNT_DISABLED");
        verify(mfa, never()).beginSecondFactor(any());
    }

    @Test
    void refuseUneInscriptionAvecUnEmailDejaPrisSansRienCreer() {
        when(accounts.emailTaken("karim.alaoui@atlasbio.ma")).thenReturn(true);
        RegisterRequest request = new RegisterRequest("Laboratoire Atlas Bio", "002345678000091",
                "Laboratoire d'analyses médicales", "8, avenue Hassan II", "Rabat", "10000", "Karim", "Alaoui",
                "Responsable achats", " Karim.Alaoui@AtlasBio.ma ", "+212 6 12 34 56 78", "motdepasse-solide",
                true, false);

        assertThat(codeOf(() -> auth.register(request))).isEqualTo("EMAIL_TAKEN");
        verify(accounts, never()).createOrganization(any());
    }

    // --- Mot de passe oublie -------------------------------------------------

    @Test
    void envoieUnLienAUsageUniqueEtNeStockeQueSonHache() {
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, null, true)));

        auth.requestPasswordReset("Salma@AlMadina.ma");

        ArgumentCaptor<String> storedHash = ArgumentCaptor.forClass(String.class);
        verify(accounts).createResetToken(eq(42L), storedHash.capture(), eq(NOW.plus(Duration.ofMinutes(15))));
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendResetLink(eq("salma@almadina.ma"), eq("Salma"), link.capture(), eq(Duration.ofMinutes(15)));

        assertThat(link.getValue()).startsWith("http://localhost:8080/mot-de-passe/nouveau?jeton=");
        String token = link.getValue().substring(link.getValue().indexOf('=') + 1);
        assertThat(storedHash.getValue()).isEqualTo(ResetTokens.hash(token)).isNotEqualTo(token);
    }

    @Test
    void nEnvoieRienPourUnEmailInconnuNiDeuxFoisDansLaMinute() {
        when(accounts.findByEmail(anyString())).thenReturn(Optional.empty());
        auth.requestPasswordReset("inconnu@labo.ma");

        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, null, true)));
        when(accounts.resetRequestedSince(eq(42L), any())).thenReturn(true);
        auth.requestPasswordReset("salma@almadina.ma");

        verify(accounts, never()).createResetToken(anyLong(), anyString(), any());
        verify(mailer, never()).sendResetLink(any(), any(), any(), any());
    }

    @Test
    void unSmtpEnPanneNeFaitPasEchouerLaDemande() {
        when(accounts.findByEmail("salma@almadina.ma")).thenReturn(Optional.of(account(0, null, true)));
        doThrow(new IllegalStateException("SMTP injoignable")).when(mailer).sendResetLink(any(), any(), any(), any());

        auth.requestPasswordReset("salma@almadina.ma");

        verify(accounts).createResetToken(eq(42L), anyString(), any());
    }

    @Test
    void unLienValableFixeLeNouveauMotDePasseEtInvalideLesAutresLiens() {
        when(accounts.findUserOfUsableResetToken(ResetTokens.hash("jeton-recu"), NOW)).thenReturn(Optional.of(42L));

        auth.resetPassword("jeton-recu", "nouveau-mot-de-passe");

        ArgumentCaptor<String> newHash = ArgumentCaptor.forClass(String.class);
        verify(accounts).changePassword(eq(42L), newHash.capture());
        assertThat(passwords.matches("nouveau-mot-de-passe", newHash.getValue())).isTrue();
        verify(accounts).consumeResetTokens(42L);
        // Le MFA n'est ni désactivé ni touché : seules les étapes de connexion en cours sont closes.
        verify(mfa).invalidateChallenges(eq(42L), anyString(), any());
        verifyNoMoreInteractions(mfa);
    }

    @Test
    void unLienExpireOuDejaUtiliseEstRefuse() {
        when(accounts.findUserOfUsableResetToken(anyString(), any())).thenReturn(Optional.empty());

        assertThat(codeOf(() -> auth.resetPassword("jeton-perime", "nouveau-mot-de-passe")))
                .isEqualTo("RESET_LINK_INVALID");
        verify(accounts, never()).changePassword(anyLong(), anyString());
    }
}
