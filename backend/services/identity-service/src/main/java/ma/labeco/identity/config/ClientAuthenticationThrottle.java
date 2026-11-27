package ma.labeco.identity.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import ma.labeco.identity.domain.LoginLock;

/**
 * Freine l'essai de secrets à la chaîne sur POST /oauth2/token, avec les
 * seuils de la connexion des comptes ({@link LoginLock} : 5 échecs, 15 min).
 *
 * <p>Compté par adresse d'origine, et non par service : verrouiller un
 * client_id permettrait à n'importe qui de couper catalog-service en se
 * trompant exprès de secret.
 *
 * <p>En mémoire : un redémarrage remet les compteurs à zéro et chaque instance
 * compte pour elle-même. C'est un frein, pas un rempart contre une attaque
 * distribuée ; la vraie défense reste des secrets longs et aléatoires.
 */
public final class ClientAuthenticationThrottle {

    /** Au-delà, les adresses dont les échecs sont anciens sont oubliées. */
    static final int MAX_TRACKED = 10_000;

    private record Attempts(int failures, Instant lockedUntil, Instant lastFailure) {
    }

    private final Clock clock;
    private final ConcurrentMap<String, Attempts> byAddress = new ConcurrentHashMap<>();

    public ClientAuthenticationThrottle(Clock clock) {
        this.clock = clock;
    }

    public boolean isLocked(String address) {
        Attempts attempts = byAddress.get(key(address));
        return attempts != null && LoginLock.isLocked(attempts.lockedUntil(), clock.instant());
    }

    /** Attente restante avant un nouvel essai ; zéro si l'adresse n'est pas bloquée. */
    public Duration retryAfter(String address) {
        Attempts attempts = byAddress.get(key(address));
        Instant now = clock.instant();
        if (attempts == null || !LoginLock.isLocked(attempts.lockedUntil(), now)) {
            return Duration.ZERO;
        }
        return Duration.between(now, attempts.lockedUntil());
    }

    public void failed(String address) {
        Instant now = clock.instant();
        byAddress.compute(key(address), (ignored, previous) -> {
            // Des échecs plus anciens qu'une durée de verrou ne comptent plus.
            int earlier = previous == null || stale(previous, now) ? 0 : previous.failures();
            LoginLock.Failure failure = LoginLock.afterFailure(earlier, now);
            return new Attempts(failure.failedAttempts(), failure.lockedUntil(), now);
        });
        if (byAddress.size() > MAX_TRACKED) {
            byAddress.entrySet().removeIf(entry -> stale(entry.getValue(), now));
        }
    }

    public void succeeded(String address) {
        byAddress.remove(key(address));
    }

    private static boolean stale(Attempts attempts, Instant now) {
        return !LoginLock.isLocked(attempts.lockedUntil(), now)
                && attempts.lastFailure().plus(LoginLock.LOCK_DURATION).isBefore(now);
    }

    private static String key(String address) {
        return address == null ? "" : address;
    }
}
