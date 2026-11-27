package ma.labeco.identity.mfa;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Journal de sécurité des comptes : une ligne dans security_event (consultable
 * par l'administrateur concerné) et une ligne de journal applicatif (logger
 * « ma.labeco.identity.security », exploitable par la supervision).
 *
 * <p>Ne reçoit JAMAIS de secret : ni secret TOTP, ni QR code, ni code saisi,
 * ni code de récupération, ni mot de passe, ni jeton, ni clé. Seulement le
 * type d'événement, des identifiants (uuid publics ou numéros internes) et
 * l'adresse IP du visiteur (vue par nginx, TrustedProxies).
 */
@Component
public class SecurityEvents {

    private static final Logger log = LoggerFactory.getLogger("ma.labeco.identity.security");

    public enum Type {
        MFA_ENROLLMENT_STARTED(false),
        MFA_ENABLED(false),
        MFA_SUCCEEDED(false),
        MFA_FAILED(true),
        MFA_LOCKED(true),
        RECOVERY_CODE_USED(true),
        RECOVERY_CODES_REGENERATED(false),
        DEVICE_REPLACEMENT_STARTED(false),
        DEVICE_REPLACED(false),
        REAUTHENTICATION_FAILED(true),
        BYPASS_ATTEMPT(true),
        CHALLENGES_INVALIDATED(false),
        EXCEPTIONAL_RESET(true),
        KEY_ROTATED(false);

        private final boolean warning;

        Type(boolean warning) {
            this.warning = warning;
        }
    }

    private final MfaRepository repository;

    public SecurityEvents(MfaRepository repository) {
        this.repository = repository;
    }

    /**
     * @param userId compte concerné (id interne) ; null s'il est inconnu
     * @param actorId auteur, s'il diffère du compte (réinitialisation par un autre administrateur)
     * @param detail  texte rédigé, sans aucune valeur secrète
     */
    public void record(Type type, Long userId, Long actorId, String detail, String ipAddress) {
        String line = "{} utilisateur={} auteur={} ip={} {}";
        if (type.warning) {
            log.warn(line, type, userId, actorId, ipAddress, detail == null ? "" : detail);
        } else {
            log.info(line, type, userId, actorId, ipAddress, detail == null ? "" : detail);
        }
        try {
            repository.insertEvent(userId, actorId, type.name(), detail, validIp(ipAddress));
        } catch (RuntimeException e) {
            // Le journal applicatif garde la trace : l'action elle-même ne doit pas échouer pour autant.
            log.error("Journal de securite : ecriture en base impossible ({})", e.getClass().getSimpleName());
        }
    }

    public void record(Type type, Long userId, String detail, String ipAddress) {
        record(type, userId, null, detail, ipAddress);
    }

    /** Une adresse IP littérale, ou rien : jamais une valeur arbitraire castée en inet. */
    private static String validIp(String ipAddress) {
        return ipAddress != null && ipAddress.matches("[0-9a-fA-F:.]{2,45}") ? ipAddress : null;
    }
}
