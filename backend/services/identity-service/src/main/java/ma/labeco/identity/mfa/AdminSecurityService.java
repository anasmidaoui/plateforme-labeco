package ma.labeco.identity.mfa;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.identity.api.dto.MfaDtos.AdminAccountView;
import ma.labeco.identity.api.dto.MfaDtos.ExceptionalResetRequest;
import ma.labeco.identity.api.dto.MfaDtos.ReauthRequest;
import ma.labeco.identity.application.AuthService;
import ma.labeco.identity.infrastructure.AccountRepository;
import ma.labeco.identity.infrastructure.AccountRepository.Account;
import ma.labeco.identity.mfa.SecurityEvents.Type;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Récupération EXCEPTIONNELLE d'un administrateur qui a perdu tous ses
 * facteurs (téléphone ET codes de récupération).
 *
 * <p>Aucun contournement du MFA : pas de mot de passe universel, pas de code
 * global. Un AUTRE administrateur, lui-même réauthentifié (mot de passe et son
 * propre facteur), motive sa demande. Alors, dans une transaction :
 * <ul>
 *   <li>le facteur, les codes de récupération et les étapes en cours du compte
 *       sont supprimés ;</li>
 *   <li>le mot de passe est remplacé par une valeur aléatoire inconnue de tous,
 *       et un lien de réinitialisation part à l'adresse du compte.</li>
 * </ul>
 * Il faut donc encore la boîte mail du compte, puis un nouveau MFA configuré
 * à la connexion suivante, avant toute session d'administration. Tout est
 * journalisé (security_event : qui, pour qui, motif, adresse IP).
 * Dernier administrateur : procédure d'exploitation hors application
 * (ops/mfa-exceptional-reset.sql, deux personnes).
 */
@Service
public class AdminSecurityService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountRepository accounts;
    private final MfaRepository mfa;
    private final MfaService mfaService;
    private final AuthService auth;
    private final PasswordEncoder passwords;
    private final SecurityEvents events;
    private final TransactionTemplate transactions;

    public AdminSecurityService(AccountRepository accounts, MfaRepository mfa, MfaService mfaService, AuthService auth,
                                PasswordEncoder passwords, SecurityEvents events, TransactionTemplate transactions) {
        this.accounts = accounts;
        this.mfa = mfa;
        this.mfaService = mfaService;
        this.auth = auth;
        this.passwords = passwords;
        this.events = events;
        this.transactions = transactions;
    }

    public List<AdminAccountView> admins() {
        return accounts.admins().stream()
                .map(a -> new AdminAccountView(a.publicId().toString(), a.email(), a.firstName(), a.lastName(),
                        a.active(), a.mfaActivatedAt() != null, a.mfaActivatedAt(), a.lastLoginAt()))
                .toList();
    }

    public AdminAccountView exceptionalReset(UUID actorSubject, UUID targetId, ExceptionalResetRequest request,
                                             String ip) {
        Account actor = mfaService.reauthenticate(actorSubject,
                new ReauthRequest(request.password(), request.code(), request.recoveryCode()), ip);
        Account target = accounts.findByPublicId(targetId)
                .filter(a -> JwtKeys.ADMIN_ROLE.equals(a.role()))
                .orElseThrow(() -> new BusinessException("ADMIN_NOT_FOUND", "Administrateur introuvable."));
        if (target.id() == actor.id()) {
            events.record(Type.BYPASS_ATTEMPT, actor.id(), "reinitialisation de son propre MFA refusee", ip);
            throw new BusinessException("SELF_RESET_FORBIDDEN", "Vous ne pouvez pas réinitialiser votre propre MFA : "
                    + "utilisez un code de récupération, ou demandez-le à un autre administrateur.");
        }
        String reason = sanitize(request.reason());
        transactions.executeWithoutResult(status -> {
            mfa.deleteFactor(target.id());
            accounts.changePassword(target.id(), passwords.encode(unguessable()));
            accounts.consumeResetTokens(target.id());
        });
        events.record(Type.EXCEPTIONAL_RESET, target.id(), actor.id(),
                "MFA et mot de passe reinitialises par un autre administrateur ; motif : " + reason, ip);
        // Le titulaire choisit un nouveau mot de passe par le lien, puis reconfigure son MFA.
        auth.requestPasswordReset(target.email());
        return admins().stream().filter(a -> a.id().equals(target.publicId().toString())).findFirst().orElseThrow();
    }

    /** Motif saisi : une ligne, sans caractère de contrôle (journal non falsifiable par saut de ligne). */
    static String sanitize(String reason) {
        String oneLine = reason == null ? "" : reason.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
        return oneLine.length() > 500 ? oneLine.substring(0, 500) : oneLine;
    }

    private static String unguessable() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
