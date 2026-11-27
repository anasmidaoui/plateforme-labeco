package ma.labeco.identity.mfa;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.identity.api.dto.AuthDtos.SessionView;
import ma.labeco.identity.api.dto.MfaDtos;
import ma.labeco.identity.api.dto.MfaDtos.EnrollmentView;
import ma.labeco.identity.api.dto.MfaDtos.LoginResponse;
import ma.labeco.identity.api.dto.MfaDtos.MfaSessionView;
import ma.labeco.identity.api.dto.MfaDtos.MfaStatusView;
import ma.labeco.identity.api.dto.MfaDtos.MfaStep;
import ma.labeco.identity.api.dto.MfaDtos.ReauthRequest;
import ma.labeco.identity.api.dto.MfaDtos.RecoveryCodesView;
import ma.labeco.identity.api.dto.MfaDtos.SecurityEventView;
import ma.labeco.identity.application.AuthService;
import ma.labeco.identity.application.TokenService;
import ma.labeco.identity.application.TokenService.IssuedToken;
import ma.labeco.identity.domain.LoginLock;
import ma.labeco.identity.domain.ResetTokens;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.AccountRepository.Account;
import ma.labeco.identity.mfa.MfaRepository.Challenge;
import ma.labeco.identity.mfa.MfaRepository.MfaState;
import ma.labeco.identity.mfa.SecurityEvents.Type;
import ma.labeco.identity.mfa.TotpSecretCipher.Sealed;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Authentification multifacteur (TOTP) des administrateurs, centralisée dans
 * identity-service.
 *
 * <p>Connexion en deux étapes :
 * <ol>
 *   <li>mot de passe et statut du compte vérifiés (AuthService) : une étape
 *       MFA est créée — jeton opaque aléatoire de 256 bits, dont seule
 *       l'empreinte SHA-256 est stockée, de courte durée, à usage unique, avec
 *       un nombre d'essais limité. Aucun JWT n'est délivré ;</li>
 *   <li>code TOTP (ou code de récupération) : étape non expirée, non utilisée,
 *       du bon type ; compte revérifié ; pas TOTP jamais utilisé ; puis, seulement,
 *       session d'administration (amr pwd, otp, mfa).</li>
 * </ol>
 * Chaque consommation est atomique (MfaRepository) : deux validations
 * simultanées ne peuvent pas consommer le même code ni la même étape.
 *
 * <p>Messages d'erreur neutres : « code incorrect ou expiré », sans dire
 * lequel des contrôles a échoué. Le journal de sécurité, lui, le dit
 * (SecurityEvents), sans jamais citer de code ni de secret.
 */
@Service
public class MfaService {

    static final String VERIFY = "verify";
    static final String ENROLL = "enroll";
    static final int RECENT_EVENTS = 15;
    private static final List<String> MFA_METHODS =
            List.of(JwtKeys.AMR_PASSWORD, JwtKeys.AMR_ONE_TIME_PASSWORD, JwtKeys.AMR_MULTI_FACTOR);

    private final AccountRepository accounts;
    private final MfaRepository mfa;
    private final TotpSecretCipher cipher;
    private final PasswordEncoder passwords;
    private final TokenService tokens;
    private final SecurityEvents events;
    private final TransactionTemplate transactions;
    private final MfaProperties properties;
    private final Clock clock;
    private final Totp totp = Totp.standard();

    public MfaService(AccountRepository accounts, MfaRepository mfa, TotpSecretCipher cipher,
                      PasswordEncoder passwords, TokenService tokens, SecurityEvents events,
                      TransactionTemplate transactions, MfaProperties properties, Clock clock) {
        this.accounts = accounts;
        this.mfa = mfa;
        this.cipher = cipher;
        this.passwords = passwords;
        this.tokens = tokens;
        this.events = events;
        this.transactions = transactions;
        this.properties = properties;
        this.clock = clock;
    }

    // --- Étape 1 : après le mot de passe ---------------------------------------------

    /**
     * Mot de passe et statut d'un administrateur déjà vérifiés : étape MFA,
     * « verify » s'il a un facteur actif, « enroll » s'il doit le configurer
     * (premier administrateur, administrateur d'avant le MFA). Aucun JWT.
     */
    public LoginResponse beginSecondFactor(Account account) {
        boolean active = mfa.find(account.id()).map(MfaState::active).orElse(false);
        String purpose = active ? VERIFY : ENROLL;
        Instant now = clock.instant();
        Instant expiresAt = now.plus(active ? properties.challengeTtl() : properties.enrollmentTtl());
        String token = ResetTokens.newToken();
        mfa.createChallenge(ResetTokens.hash(token), account.id(), purpose, now, expiresAt);
        return LoginResponse.secondFactor(new MfaStep(token, purpose, expiresAt.toEpochMilli()));
    }

    // --- Première configuration ---------------------------------------------------------

    /** Nouveau secret, en attente de confirmation ; le QR code n'est montré qu'ici. */
    public EnrollmentView startEnrollment(String challengeToken, String ip) {
        ChallengeContext context = challenge(challengeToken, ENROLL, ip);
        if (mfa.find(context.account().id()).map(MfaState::active).orElse(false)) {
            bypass(context.account().id(), "configuration demandee alors que le MFA est deja actif", ip);
            throw challengeInvalid();
        }
        EnrollmentView view = newPendingSecret(context.account());
        events.record(Type.MFA_ENROLLMENT_STARTED, context.account().id(), "premier appareil", ip);
        return view;
    }

    /**
     * Premier code de l'application : le MFA n'est actif qu'à partir d'ici. Les
     * codes de récupération sont générés et renvoyés UNE fois, avec la session.
     */
    public MfaSessionView confirmEnrollment(String challengeToken, String code, String ip) {
        ChallengeContext context = challenge(challengeToken, ENROLL, ip);
        Account account = context.account();
        MfaState state = mfa.find(account.id()).filter(s -> !s.active()).orElseThrow(MfaService::challengeInvalid);
        Instant now = clock.instant();
        requireNotLocked(state, now);
        Sealed pending = freshPending(state, now);
        long step = matchCode(account.id(), pending, code, -1)
                .orElseThrow(() -> failure(context, state, "premier code incorrect", ip));

        List<String> recoveryCodes = RecoveryCodes.generate();
        Boolean done = transactions.execute(status -> {
            if (mfa.consumeChallenge(context.tokenHash(), now, properties.challengeAttempts()) != 1
                    || mfa.activatePending(account.id(), step, now) != 1) {
                status.setRollbackOnly();
                return false;
            }
            mfa.replaceRecoveryCodes(account.id(), recoveryCodes.stream()
                    .map(c -> RecoveryCodes.hash(account.id(), c)).toList());
            accounts.recordSuccessfulLogin(account.id());
            return true;
        });
        if (!Boolean.TRUE.equals(done)) {
            bypass(account.id(), "confirmation concurrente de la configuration", ip);
            throw challengeInvalid();
        }
        events.record(Type.MFA_ENABLED, account.id(), "TOTP actif, " + recoveryCodes.size()
                + " codes de recuperation generes", ip);
        return MfaDtos.session(openSession(account), recoveryCodes, recoveryCodes.size());
    }

    // --- Étape 2 : code de l'application ou code de récupération ----------------------------

    public MfaSessionView verify(String challengeToken, String code, String recoveryCode, String ip) {
        boolean useRecovery = (code == null || code.isBlank()) && recoveryCode != null && !recoveryCode.isBlank();
        if (!useRecovery && (code == null || code.isBlank())) {
            throw new BusinessException("MFA_CODE_REQUIRED", "Saisissez le code à 6 chiffres de votre application.");
        }
        ChallengeContext context = challenge(challengeToken, VERIFY, ip);
        Account account = context.account();
        MfaState state = mfa.find(account.id()).filter(MfaState::active).orElseThrow(MfaService::challengeInvalid);
        Instant now = clock.instant();
        requireNotLocked(state, now);

        if (useRecovery) {
            String normalized = RecoveryCodes.normalize(recoveryCode);
            if (normalized.isEmpty()) {
                throw failure(context, state, "code de recuperation mal forme", ip);
            }
            String hash = RecoveryCodes.hash(account.id(), normalized);
            Boolean done = transactions.execute(status -> {
                if (mfa.consumeRecoveryCode(account.id(), hash) != 1) {
                    return false;
                }
                if (mfa.consumeChallenge(context.tokenHash(), now, properties.challengeAttempts()) != 1) {
                    status.setRollbackOnly();
                    return null;
                }
                return true;
            });
            if (done == null) {
                bypass(account.id(), "validation concurrente de la meme etape", ip);
                throw challengeInvalid();
            }
            if (!done) {
                throw failure(context, state, "code de recuperation inconnu ou deja utilise", ip);
            }
            int remaining = mfa.remainingRecoveryCodes(account.id());
            events.record(Type.RECOVERY_CODE_USED, account.id(), "codes restants : " + remaining, ip);
            return succeed(account, state, remaining, ip);
        }

        OptionalLong step = matchCode(account.id(), state.secret(), code, state.lastUsedStep());
        if (step.isEmpty()) {
            boolean replay = matchCode(account.id(), state.secret(), code, -1).isPresent();
            throw failure(context, state, replay ? "code deja utilise (rejeu)" : "code incorrect", ip);
        }
        Boolean done = transactions.execute(status -> {
            if (mfa.consumeStep(account.id(), step.getAsLong()) != 1) {
                return false;
            }
            if (mfa.consumeChallenge(context.tokenHash(), now, properties.challengeAttempts()) != 1) {
                status.setRollbackOnly();
                return null;
            }
            return true;
        });
        if (done == null) {
            bypass(account.id(), "validation concurrente de la meme etape", ip);
            throw challengeInvalid();
        }
        if (!done) {
            throw failure(context, state, "code deja utilise (validation concurrente)", ip);
        }
        return succeed(account, state, null, ip);
    }

    private MfaSessionView succeed(Account account, MfaState state, Integer remaining, String ip) {
        // Compte revérifié APRÈS la consommation : suspendu entre-temps, pas de session.
        Account current = accounts.findById(account.id()).filter(Account::active)
                .filter(a -> JwtKeys.ADMIN_ROLE.equals(a.role()))
                .orElseThrow(() -> {
                    events.record(Type.BYPASS_ATTEMPT, account.id(), "compte desactive pendant l'etape MFA", ip);
                    return accountDisabled();
                });
        mfa.clearFailures(current.id());
        accounts.recordSuccessfulLogin(current.id());
        resealIfNeeded(current.id(), state);
        events.record(Type.MFA_SUCCEEDED, current.id(), remaining == null ? "code TOTP" : "code de recuperation", ip);
        return MfaDtos.session(openSession(current), null, remaining);
    }

    // --- Gestion par l'administrateur connecté (session avec MFA) ---------------------------

    public MfaStatusView status(UUID subject) {
        Account account = sessionAdmin(subject);
        Optional<MfaState> state = mfa.find(account.id());
        Instant now = clock.instant();
        List<SecurityEventView> recent = mfa.recentEvents(account.id(), RECENT_EVENTS).stream()
                .map(e -> new SecurityEventView(e.type(), e.detail(), e.ipAddress(), e.at()))
                .toList();
        return new MfaStatusView(
                true,
                state.map(MfaState::active).orElse(false),
                state.map(MfaState::activatedAt).orElse(null),
                mfa.remainingRecoveryCodes(account.id()),
                state.map(s -> s.active() && s.pending() != null && !pendingExpired(s, now)).orElse(false),
                accounts.lastLoginAt(account.id()).orElse(null),
                recent);
    }

    /** Nouvelle série de codes : l'ancienne ne vaut plus rien. Mot de passe + facteur exigés. */
    public RecoveryCodesView regenerateRecoveryCodes(UUID subject, ReauthRequest request, String ip) {
        Account account = reauthenticate(subject, request, ip);
        List<String> codes = RecoveryCodes.generate();
        transactions.executeWithoutResult(status -> mfa.replaceRecoveryCodes(account.id(),
                codes.stream().map(c -> RecoveryCodes.hash(account.id(), c)).toList()));
        events.record(Type.RECOVERY_CODES_REGENERATED, account.id(), codes.size() + " codes, l'ancienne serie est invalidee", ip);
        return new RecoveryCodesView(codes);
    }

    /** Remplacement de l'appareil : nouveau secret en attente ; l'ancien reste actif jusqu'à confirmation. */
    public EnrollmentView startDeviceReplacement(UUID subject, ReauthRequest request, String ip) {
        Account account = reauthenticate(subject, request, ip);
        EnrollmentView view = newPendingSecret(account);
        events.record(Type.DEVICE_REPLACEMENT_STARTED, account.id(), "nouvel appareil en attente de confirmation", ip);
        return view;
    }

    /** Premier code du NOUVEL appareil : il remplace l'ancien, qui ne sert plus à rien. */
    public MfaStatusView confirmDeviceReplacement(UUID subject, String code, String ip) {
        Account account = sessionAdmin(subject);
        Instant now = clock.instant();
        MfaState state = mfa.find(account.id()).filter(MfaState::active)
                .orElseThrow(() -> new BusinessException("MFA_NOT_PENDING", "Aucun remplacement d'appareil en cours."));
        requireNotLocked(state, now);
        Sealed pending = freshPending(state, now);
        OptionalLong step = matchCode(account.id(), pending, code, -1);
        if (step.isEmpty()) {
            registerAccountFailure(state, now, ip, "code du nouvel appareil incorrect");
            throw codeInvalid();
        }
        if (transactions.execute(status -> mfa.activatePending(account.id(), step.getAsLong(), now)) != 1) {
            throw new BusinessException("MFA_NOT_PENDING", "Aucun remplacement d'appareil en cours.");
        }
        mfa.invalidateChallenges(account.id());
        events.record(Type.DEVICE_REPLACED, account.id(), "l'ancien appareil ne genere plus de code valable", ip);
        return status(subject);
    }

    /** Mot de passe réinitialisé, MFA réinitialisé… : les étapes de connexion en cours ne servent plus. */
    public void invalidateChallenges(long userId, String reason, String ip) {
        int count = mfa.invalidateChallenges(userId);
        if (count > 0) {
            events.record(Type.CHALLENGES_INVALIDATED, userId, count + " etape(s) MFA close(s) : " + reason, ip);
        }
    }

    /**
     * Mot de passe ET facteur existant (code de l'application, ou code de
     * récupération si l'appareil est perdu), avant une opération sensible.
     * Les échecs comptent dans les mêmes verrous que la connexion.
     */
    public Account reauthenticate(UUID subject, ReauthRequest request, String ip) {
        Account account = sessionAdmin(subject);
        Instant now = clock.instant();
        if (LoginLock.isLocked(account.lockedUntil(), now)) {
            throw new BusinessException("ACCOUNT_LOCKED", "Trop d'essais : réessayez dans "
                    + LoginLock.minutesLeft(account.lockedUntil(), now) + " min.");
        }
        if (!passwords.matches(request.password(), account.passwordHash())) {
            LoginLock.Failure failure = LoginLock.afterFailure(account.failedAttempts(), now);
            accounts.recordFailedLogin(account.id(), failure.failedAttempts(), failure.lockedUntil());
            events.record(Type.REAUTHENTICATION_FAILED, account.id(), "mot de passe incorrect", ip);
            throw reauthFailed();
        }
        MfaState state = mfa.find(account.id()).filter(MfaState::active).orElseThrow(MfaService::reauthFailed);
        requireNotLocked(state, now);
        boolean useRecovery = (request.code() == null || request.code().isBlank())
                && request.recoveryCode() != null && !request.recoveryCode().isBlank();
        boolean accepted;
        if (useRecovery) {
            String normalized = RecoveryCodes.normalize(request.recoveryCode());
            accepted = !normalized.isEmpty()
                    && mfa.consumeRecoveryCode(account.id(), RecoveryCodes.hash(account.id(), normalized)) == 1;
            if (accepted) {
                events.record(Type.RECOVERY_CODE_USED, account.id(), "nouvelle verification, codes restants : "
                        + mfa.remainingRecoveryCodes(account.id()), ip);
            }
        } else {
            OptionalLong step = matchCode(account.id(), state.secret(), request.code(), state.lastUsedStep());
            accepted = step.isPresent() && mfa.consumeStep(account.id(), step.getAsLong()) == 1;
        }
        if (!accepted) {
            registerAccountFailure(state, now, ip, "nouvelle verification : facteur incorrect");
            throw reauthFailed();
        }
        mfa.clearFailures(account.id());
        accounts.clearFailedLogins(account.id());
        return account;
    }

    // --- Outils ---------------------------------------------------------------------------

    private record ChallengeContext(String tokenHash, Challenge challenge, Account account) {
    }

    /** Étape utilisable, du type attendu, d'un administrateur actif ; sinon refus neutre. */
    private ChallengeContext challenge(String token, String purpose, String ip) {
        if (token == null || token.isBlank() || token.length() > 100) {
            throw challengeInvalid();
        }
        String hash = ResetTokens.hash(token);
        Instant now = clock.instant();
        Challenge challenge = mfa.findUsableChallenge(hash, now, properties.challengeAttempts())
                .orElseThrow(MfaService::challengeInvalid);
        if (!purpose.equals(challenge.purpose())) {
            bypass(challenge.userId(), "etape « " + challenge.purpose() + " » presentee pour « " + purpose + " »", ip);
            throw challengeInvalid();
        }
        Account account = accounts.findById(challenge.userId()).orElseThrow(MfaService::challengeInvalid);
        if (!account.active() || !JwtKeys.ADMIN_ROLE.equals(account.role())) {
            mfa.invalidateChallenges(account.id());
            events.record(Type.BYPASS_ATTEMPT, account.id(), "etape MFA d'un compte desactive ou non administrateur", ip);
            throw accountDisabled();
        }
        return new ChallengeContext(hash, challenge, account);
    }

    private EnrollmentView newPendingSecret(Account account) {
        byte[] secret = Totp.newSecret();
        try {
            mfa.savePending(account.id(), cipher.seal(account.id(), secret), clock.instant());
            String uri = totp.otpauthUri(properties.issuer(), account.email(), secret);
            Instant expiresAt = clock.instant().plus(properties.pendingTtl());
            return new EnrollmentView(properties.issuer(), account.email(), groupsOfFour(Base32.encode(secret)), uri,
                    QrCodes.svgDataUri(uri), totp.otpauthAlgorithm(), totp.digits(), (int) totp.periodSeconds(),
                    expiresAt.toEpochMilli());
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    private Sealed freshPending(MfaState state, Instant now) {
        if (state.pending() == null || pendingExpired(state, now)) {
            throw new BusinessException("MFA_SETUP_EXPIRED",
                    "La configuration a expiré : recommencez pour obtenir un nouveau QR code.");
        }
        return state.pending();
    }

    private boolean pendingExpired(MfaState state, Instant now) {
        return state.pendingCreatedAt() == null || !state.pendingCreatedAt().plus(properties.pendingTtl()).isAfter(now);
    }

    private OptionalLong matchCode(long userId, Sealed sealed, String code, long lastUsedStep) {
        byte[] secret = cipher.open(userId, sealed);
        try {
            return totp.match(secret, code, clock.instant(), lastUsedStep);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    private void requireNotLocked(MfaState state, Instant now) {
        if (LoginLock.isLocked(state.lockedUntil(), now)) {
            throw new BusinessException("MFA_LOCKED", "Trop de codes incorrects : réessayez dans "
                    + LoginLock.minutesLeft(state.lockedUntil(), now) + " min.");
        }
    }

    /** Un échec : un essai de moins sur l'étape, un de plus sur le compte ; message neutre. */
    private BusinessException failure(ChallengeContext context, MfaState state, String reason, String ip) {
        mfa.recordChallengeFailure(context.tokenHash(), properties.challengeAttempts());
        registerAccountFailure(state, clock.instant(), ip, reason);
        return codeInvalid();
    }

    /**
     * Verrou du deuxième facteur : {@value LoginLock#MAX_FAILURES} échecs, 15 min.
     * Il ne bloque que l'étape MFA, et seul qui connaît le mot de passe l'atteint :
     * un inconnu ne peut pas verrouiller un administrateur par ce biais.
     */
    private void registerAccountFailure(MfaState state, Instant now, String ip, String reason) {
        LoginLock.Failure failure = LoginLock.afterFailure(state.failedAttempts(), now);
        mfa.recordFailure(state.userId(), failure.failedAttempts(), failure.lockedUntil());
        events.record(Type.MFA_FAILED, state.userId(), reason, ip);
        if (failure.locks()) {
            mfa.invalidateChallenges(state.userId());
            events.record(Type.MFA_LOCKED, state.userId(), "deuxieme facteur verrouille 15 min", ip);
        }
    }

    private void bypass(long userId, String detail, String ip) {
        events.record(Type.BYPASS_ATTEMPT, userId, detail, ip);
    }

    /** Rotation de clé : le secret, déchiffré pour ce code, est rechiffré sous la clé courante. */
    private void resealIfNeeded(long userId, MfaState state) {
        if (state.secret() == null || cipher.isCurrent(state.secret().keyVersion())) {
            return;
        }
        byte[] secret = cipher.open(userId, state.secret());
        try {
            if (mfa.reseal(userId, state.secret().keyVersion(), cipher.seal(userId, secret)) == 1) {
                events.record(Type.KEY_ROTATED, userId, "secret rechiffre de v" + state.secret().keyVersion()
                        + " vers v" + cipher.currentVersion(), null);
            }
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    private Account sessionAdmin(UUID subject) {
        return accounts.findByPublicId(subject).filter(Account::active)
                .filter(a -> JwtKeys.ADMIN_ROLE.equals(a.role()))
                .orElseThrow(() -> new BusinessException("SESSION_EXPIRED",
                        "Votre session n'est plus valide. Reconnectez-vous."));
    }

    private SessionView openSession(Account account) {
        IssuedToken token = tokens.issue(account.publicId(), account.email(), account.role(),
                account.organizationId(), MFA_METHODS);
        return new SessionView(AuthService.toView(account), token.value(), token.expiresAt().toEpochMilli());
    }

    static String groupsOfFour(String text) {
        return String.join(" ", text.split("(?<=\\G.{4})"));
    }

    static BusinessException challengeInvalid() {
        return new BusinessException("MFA_CHALLENGE_INVALID",
                "Cette étape de connexion a expiré ou a déjà servi : reconnectez-vous.");
    }

    static BusinessException codeInvalid() {
        return new BusinessException("MFA_INVALID", "Code incorrect ou expiré. Vérifiez l'heure de votre téléphone, "
                + "puis saisissez le code affiché.");
    }

    static BusinessException reauthFailed() {
        return new BusinessException("REAUTH_FAILED", "Mot de passe ou code incorrect.");
    }

    static BusinessException accountDisabled() {
        return new BusinessException("ACCOUNT_DISABLED", "Ce compte est désactivé. Contactez votre interlocuteur LabEco.");
    }
}
