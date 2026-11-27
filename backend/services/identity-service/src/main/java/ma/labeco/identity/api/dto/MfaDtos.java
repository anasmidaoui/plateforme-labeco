package ma.labeco.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import ma.labeco.identity.api.dto.AuthDtos.SessionView;
import ma.labeco.identity.api.dto.AuthDtos.UserView;

/**
 * Contrats de l'API du MFA (TOTP) des administrateurs. Aucun ne renvoie un
 * secret après la configuration : seule {@link EnrollmentView} le porte, le
 * temps de le scanner.
 */
public final class MfaDtos {

    private MfaDtos() {
    }

    /**
     * Étape suivant le mot de passe d'un administrateur : un jeton opaque à
     * renvoyer avec le code. Pas un JWT : il n'ouvre aucune route.
     *
     * @param action « verify » (code de l'application) ou « enroll » (MFA à configurer d'abord)
     */
    public record MfaStep(String challenge, String action, long expiresAt) {
    }

    /**
     * Réponse de /api/auth/login : une session (client, comme avant), ou une
     * étape MFA sans session ni profil (administrateur).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LoginResponse(UserView user, String token, Long expiresAt, MfaStep mfa) {

        public static LoginResponse session(SessionView session) {
            return new LoginResponse(session.user(), session.token(), session.expiresAt(), null);
        }

        public static LoginResponse secondFactor(MfaStep step) {
            return new LoginResponse(null, null, null, step);
        }

        /** La session, pour un client ; jamais pour une étape MFA. */
        public SessionView toSession() {
            if (token == null) {
                throw new IllegalStateException("Etape MFA : aucune session n'est ouverte.");
            }
            return new SessionView(user, token, expiresAt);
        }
    }

    public record ChallengeRequest(
            @NotBlank(message = "Étape de connexion manquante : reconnectez-vous.")
            @Size(max = 100, message = "Étape de connexion invalide : reconnectez-vous.")
            String challenge) {
    }

    public record EnrollmentConfirmRequest(
            @NotBlank(message = "Étape de connexion manquante : reconnectez-vous.")
            @Size(max = 100, message = "Étape de connexion invalide : reconnectez-vous.")
            String challenge,
            @NotBlank(message = "Saisissez le code à 6 chiffres affiché par l'application.")
            @Size(max = 20, message = "Code invalide.")
            String code) {
    }

    /** Deuxième facteur : le code de l'application, OU un code de récupération. */
    public record VerifyRequest(
            @NotBlank(message = "Étape de connexion manquante : reconnectez-vous.")
            @Size(max = 100, message = "Étape de connexion invalide : reconnectez-vous.")
            String challenge,
            @Size(max = 20, message = "Code invalide.")
            String code,
            @Size(max = 40, message = "Code de récupération invalide.")
            String recoveryCode) {
    }

    /** Nouvelle vérification avant une opération sensible : mot de passe ET facteur existant. */
    public record ReauthRequest(
            @NotBlank(message = "Saisissez votre mot de passe.")
            @Size(max = 200, message = "Mot de passe invalide.")
            String password,
            @Size(max = 20, message = "Code invalide.")
            String code,
            @Size(max = 40, message = "Code de récupération invalide.")
            String recoveryCode) {
    }

    public record CodeRequest(
            @NotBlank(message = "Saisissez le code à 6 chiffres affiché par la nouvelle application.")
            @Size(max = 20, message = "Code invalide.")
            String code) {
    }

    /**
     * Ce qu'il faut pour configurer l'application d'authentification, montré
     * UNE fois : QR code (data: URI SVG), lien otpauth:// et secret à saisir à
     * la main. Plus jamais accessible une fois le MFA confirmé.
     */
    public record EnrollmentView(
            String issuer,
            String account,
            String secret,
            String otpauthUri,
            String qrCode,
            String algorithm,
            int digits,
            int period,
            long expiresAt) {

        /** Jamais le secret dans un journal, même par un toString() oublié. */
        @Override
        public String toString() {
            return "EnrollmentView[account=" + account + ", secret=***]";
        }
    }

    /**
     * Session ouverte après le deuxième facteur. Les codes de récupération n'y
     * figurent qu'une fois, à l'activation du MFA.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MfaSessionView(
            UserView user,
            String token,
            long expiresAt,
            List<String> recoveryCodes,
            Integer recoveryCodesRemaining) {

        @Override
        public String toString() {
            return "MfaSessionView[user=" + (user == null ? null : user.id()) + ", token=***, recoveryCodes=***]";
        }
    }

    public record RecoveryCodesView(List<String> recoveryCodes) {

        @Override
        public String toString() {
            return "RecoveryCodesView[***]";
        }
    }

    public record SecurityEventView(String type, String detail, String ipAddress, Instant at) {
    }

    /** Page « Sécurité » de la console. */
    public record MfaStatusView(
            boolean required,
            boolean enabled,
            Instant activatedAt,
            int recoveryCodesRemaining,
            boolean deviceReplacementPending,
            Instant lastLoginAt,
            List<SecurityEventView> recentEvents) {
    }

    /** Administrateur, tel que la console le liste (réinitialisation exceptionnelle). */
    public record AdminAccountView(
            String id,
            String email,
            String firstName,
            String lastName,
            boolean active,
            boolean mfaEnabled,
            Instant mfaActivatedAt,
            Instant lastLoginAt) {
    }

    /**
     * Réinitialisation exceptionnelle du MFA d'un AUTRE administrateur : celui
     * qui la fait se réauthentifie (mot de passe + son propre facteur) et
     * motive sa demande, conservée au journal de sécurité.
     */
    public record ExceptionalResetRequest(
            @NotBlank(message = "Saisissez votre mot de passe.")
            @Size(max = 200, message = "Mot de passe invalide.")
            String password,
            @Size(max = 20, message = "Code invalide.")
            String code,
            @Size(max = 40, message = "Code de récupération invalide.")
            String recoveryCode,
            @NotBlank(message = "Indiquez le motif (ticket, demande vérifiée…).")
            @Size(min = 10, max = 500, message = "Le motif doit faire entre 10 et 500 caractères.")
            String reason) {
    }

    /** Pour les réponses qui renvoient la session telle quelle. */
    public static MfaSessionView session(SessionView session, List<String> recoveryCodes, Integer remaining) {
        return new MfaSessionView(session.user(), session.token(), session.expiresAt(), recoveryCodes, remaining);
    }
}
