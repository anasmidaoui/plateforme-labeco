package ma.labeco.common.security;

/**
 * Jeton de service impossible à obtenir. L'appel qui en avait besoin échoue :
 * aucun jeton expiré ni fabriqué sur place ne le remplace.
 *
 * <p>Le message nomme le service, le destinataire et les permissions, jamais le
 * secret, le jeton, ni le corps brut d'une réponse.
 */
public class ServiceTokenException extends RuntimeException {

    public enum Reason {
        /** identity-service injoignable (connexion refusée, coupée) ou en erreur (5xx). */
        UNREACHABLE,
        /** identity-service n'a pas répondu dans le délai. */
        TIMEOUT,
        /** Identifiants du service refusés (401, invalid_client). */
        INVALID_CLIENT,
        /** Permission refusée (invalid_scope, unauthorized_client) ou accordée en partie seulement. */
        PERMISSION_DENIED,
        /** Demande refusée pour une autre raison (invalid_request, unsupported_grant_type…). */
        REJECTED,
        /** Réponse inexploitable : statut, type, JSON, access_token, token_type, expires_in… */
        INVALID_RESPONSE,
        /** Jeton déjà expiré, ou presque, à sa réception. */
        EXPIRED_TOKEN
    }

    private final Reason reason;

    public ServiceTokenException(Reason reason, String message) {
        this(reason, message, null);
    }

    public ServiceTokenException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
