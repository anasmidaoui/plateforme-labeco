package ma.labeco.identity.application;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.api.dto.AuthDtos.RegisterRequest;
import ma.labeco.identity.api.dto.AuthDtos.SessionView;
import ma.labeco.identity.api.dto.AuthDtos.UserView;
import ma.labeco.identity.api.dto.MfaDtos.LoginResponse;
import ma.labeco.identity.application.TokenService.IssuedToken;
import ma.labeco.identity.domain.LoginLock;
import ma.labeco.identity.domain.LoginSpace;
import ma.labeco.identity.domain.ResetTokens;
import ma.labeco.identity.domain.Slugs;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.AccountRepository.Account;
import ma.labeco.identity.infrastructure.AccountRepository.NewOrganization;
import ma.labeco.identity.infrastructure.AccountRepository.NewSite;
import ma.labeco.identity.infrastructure.AccountRepository.NewUser;
import ma.labeco.identity.mfa.MfaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cas d'usage des comptes : inscription d'un laboratoire, connexion, profil. */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** BCrypt ignore tout ce qui depasse 72 octets ; Spring refuse meme de les hacher. */
    private static final int BCRYPT_MAX_BYTES = 72;

    /** LabEco n'a pas de ligne organization : l'administrateur appartient a la maison. */
    private static final String STAFF_COMPANY = "LabEco Maroc S.A.R.L.";

    /** Duree d'un lien « mot de passe oublie » : celle annoncee sur la page de demande. */
    static final Duration RESET_VALIDITY = Duration.ofMinutes(15);

    /** Pas plus d'un e-mail par minute et par compte, quel que soit le nombre de clics. */
    static final Duration RESET_COOLDOWN = Duration.ofMinutes(1);

    private final AccountRepository accounts;
    private final PasswordEncoder passwords;
    private final TokenService tokens;
    private final Clock clock;
    private final ResetMailer mailer;
    private final Executor background;
    private final String resetPageUrl;
    private final MfaService mfa;

    /**
     * Hache de reference : un e-mail inconnu coute le meme temps de BCrypt
     * qu'un mauvais mot de passe. Sans lui, la duree de la reponse dirait
     * quels e-mails ont un compte.
     */
    private final String timingHash;

    public AuthService(AccountRepository accounts, PasswordEncoder passwords, TokenService tokens, Clock clock,
                       ResetMailer mailer,
                       @Qualifier("applicationTaskExecutor") Executor background,
                       @Value("${labeco.front-url}") String frontUrl,
                       MfaService mfa) {
        this.mfa = mfa;
        this.accounts = accounts;
        this.passwords = passwords;
        this.tokens = tokens;
        this.clock = clock;
        this.mailer = mailer;
        this.background = background;
        this.resetPageUrl = frontUrl.replaceAll("/+$", "") + "/mot-de-passe/nouveau";
        this.timingHash = passwords.encode("labeco-timing-reference");
    }

    @Transactional
    public SessionView register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        checkPasswordLength(request.password());
        if (accounts.emailTaken(email)) {
            throw new BusinessException("EMAIL_TAKEN",
                    "Un compte existe déjà avec cet e-mail. Connectez-vous, ou utilisez « Mot de passe oublié ».");
        }
        if (accounts.iceTaken(request.ice())) {
            throw new BusinessException("ICE_TAKEN",
                    "Ce laboratoire (ICE " + request.ice() + ") a déjà un compte. "
                            + "Demandez à son responsable de vous y ajouter.");
        }

        String company = request.company().trim();
        long organizationId = accounts.createOrganization(new NewOrganization(
                company, uniqueSlug(company), request.ice(), request.laboratoryType().trim()));
        accounts.createDefaultSite(organizationId, new NewSite(
                request.firstName().trim() + " " + request.lastName().trim(),
                request.phone().trim(),
                request.address().trim(),
                request.city().trim(),
                request.postalCode()));
        accounts.createOwner(new NewUser(
                email,
                passwords.encode(request.password()),
                request.firstName().trim(),
                request.lastName().trim(),
                request.phone().trim(),
                request.role().trim(),
                organizationId));

        Account account = accounts.findByEmail(email).orElseThrow();
        log.info("Laboratoire inscrit : organisation {}, en attente de validation", organizationId);
        return openSession(account);
    }

    /** Connexion a la boutique : toujours une session (un administrateur y est refuse). */
    public SessionView login(String rawEmail, String password) {
        return login(rawEmail, password, LoginSpace.BOUTIQUE).toSession();
    }

    /**
     * Pas de @Transactional : chaque echec doit etre enregistre meme si la
     * connexion est refusee par une exception, qu'une transaction annulerait.
     *
     * <p>Un client recoit sa session. Un administrateur, mot de passe et statut
     * verifies, ne recoit qu'une etape MFA : aucun JWT avant le deuxieme facteur
     * (MfaService), quel que soit l'environnement.
     *
     * @param space site depuis lequel on se connecte : la boutique n'ouvre de
     *              session qu'aux clients, la console qu'aux administrateurs
     */
    public LoginResponse login(String rawEmail, String password, LoginSpace space) {
        Instant now = clock.instant();
        Optional<Account> found = accounts.findByEmail(normalizeEmail(rawEmail));
        if (found.isEmpty()) {
            passwords.matches(password, timingHash);
            throw invalidCredentials();
        }

        Account account = found.get();
        // Verrouille : on ne regarde meme pas le mot de passe, sinon le verrou
        // laisserait continuer l'essai a l'aveugle.
        if (LoginLock.isLocked(account.lockedUntil(), now)) {
            throw locked(account.lockedUntil(), now);
        }
        if (!passwords.matches(password, account.passwordHash())) {
            LoginLock.Failure failure = LoginLock.afterFailure(account.failedAttempts(), now);
            accounts.recordFailedLogin(account.id(), failure.failedAttempts(), failure.lockedUntil());
            throw failure.locks() ? locked(failure.lockedUntil(), now) : invalidCredentials();
        }
        // Apres le mot de passe : sans lui, on n'apprend pas qu'un compte est desactive.
        if (!account.active()) {
            throw new BusinessException("ACCOUNT_DISABLED",
                    "Ce compte est désactivé. Contactez votre interlocuteur LabEco.");
        }
        space.requireRole(account.role());

        if ("admin".equals(account.role())) {
            // Mot de passe juste : son compteur d'echecs repart de zero ; la
            // connexion, elle, n'aura lieu qu'apres le deuxieme facteur.
            accounts.clearFailedLogins(account.id());
            return mfa.beginSecondFactor(account);
        }
        accounts.recordSuccessfulLogin(account.id());
        return LoginResponse.session(openSession(account));
    }

    public UserView profile(String subject) {
        return parseUuid(subject)
                .flatMap(accounts::findByPublicId)
                .filter(Account::active)
                .map(AuthService::toView)
                .orElseThrow(() -> new BusinessException("SESSION_EXPIRED",
                        "Votre session n'est plus valide. Reconnectez-vous."));
    }

    /**
     * Envoie un lien a usage unique. La reponse est la meme que le compte
     * existe ou non, et l'e-mail part en tache de fond : ni le contenu ni la
     * duree de la reponse ne disent si l'adresse a un compte.
     */
    public void requestPasswordReset(String rawEmail) {
        Optional<Account> found = accounts.findByEmail(normalizeEmail(rawEmail)).filter(Account::active);
        if (found.isEmpty()) {
            return;
        }
        Account account = found.get();
        Instant now = clock.instant();
        if (accounts.resetRequestedSince(account.id(), now.minus(RESET_COOLDOWN))) {
            log.info("Reinitialisation deja demandee il y a moins d'une minute pour {}", account.publicId());
            return;
        }

        String token = ResetTokens.newToken();
        accounts.createResetToken(account.id(), ResetTokens.hash(token), now.plus(RESET_VALIDITY));
        String link = resetPageUrl + "?jeton=" + token;
        background.execute(() -> {
            try {
                mailer.sendResetLink(account.email(), account.firstName(), link, RESET_VALIDITY);
                log.info("Lien de reinitialisation envoye au compte {}", account.publicId());
            } catch (RuntimeException e) {
                log.error("Envoi du lien de reinitialisation impossible pour {} : {}",
                        account.publicId(), e.getMessage());
            }
        });
    }

    /** Fixe le nouveau mot de passe ; le lien, et tout autre lien en cours, ne servent plus. */
    @Transactional
    public void resetPassword(String token, String newPassword) {
        checkPasswordLength(newPassword);
        long userId = accounts.findUserOfUsableResetToken(ResetTokens.hash(token), clock.instant())
                .orElseThrow(() -> new BusinessException("RESET_LINK_INVALID",
                        "Ce lien n'est plus valable : il a déjà servi ou a expiré. Faites une nouvelle demande."));
        accounts.changePassword(userId, passwords.encode(newPassword));
        accounts.consumeResetTokens(userId);
        // Le MFA reste actif, secrets et codes de recuperation compris : seul le
        // mot de passe change. Les etapes MFA ouvertes avec l'ANCIEN mot de passe
        // ne servent plus. Aucune session n'est ouverte ici (connexion ensuite,
        // deuxieme facteur compris).
        mfa.invalidateChallenges(userId, "mot de passe reinitialise", null);
        log.info("Mot de passe reinitialise pour l'utilisateur {}", userId);
    }

    private static void checkPasswordLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException("PASSWORD_TOO_LONG",
                    "Le mot de passe est trop long : 72 octets au maximum.");
        }
    }

    private SessionView openSession(Account account) {
        IssuedToken token = tokens.issue(account.publicId(), account.email(), account.role(),
                account.organizationId());
        return new SessionView(toView(account), token.value(), token.expiresAt().toEpochMilli());
    }

    public static UserView toView(Account account) {
        boolean staff = "admin".equals(account.role());
        return new UserView(
                account.publicId().toString(),
                account.firstName(),
                account.lastName(),
                account.email(),
                account.role(),
                staff ? STAFF_COMPANY : nullToEmpty(account.company()),
                nullToEmpty(account.ice()),
                staff ? nullToEmpty(account.jobTitle()) : nullToEmpty(account.laboratoryType()),
                nullToEmpty(account.city()),
                nullToEmpty(account.phone()),
                account.creditLimit() == null ? BigDecimal.ZERO : account.creditLimit(),
                // L'encours consomme viendra de billing-service, qui n'expose rien encore.
                BigDecimal.ZERO,
                account.accountManager() != null ? account.accountManager()
                        : staff ? "—" : "En cours d'attribution",
                staff ? "" : nullToEmpty(account.organizationStatus()),
                account.paymentTermsDays() == null ? 0 : account.paymentTermsDays());
    }

    private String uniqueSlug(String company) {
        String base = Slugs.of(company);
        String slug = base;
        for (int n = 2; accounts.slugTaken(slug); n++) {
            slug = base + "-" + n;
        }
        return slug;
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static Optional<UUID> parseUuid(String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static BusinessException invalidCredentials() {
        // Meme message pour un e-mail inconnu et un mauvais mot de passe.
        return new BusinessException("INVALID_CREDENTIALS",
                "Identifiants incorrects. Vérifiez votre e-mail professionnel et votre mot de passe.");
    }

    private static BusinessException locked(Instant lockedUntil, Instant now) {
        return new BusinessException("ACCOUNT_LOCKED",
                "Compte verrouillé après " + LoginLock.MAX_FAILURES + " essais infructueux. Réessayez dans "
                        + LoginLock.minutesLeft(lockedUntil, now) + " min.");
    }
}
