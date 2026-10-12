package ma.labeco.identity.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * Verrouillage apres echecs repetes : freine l'essai de mots de passe a la
 * chaine sur un compte donne.
 */
public final class LoginLock {

    public static final int MAX_FAILURES = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private LoginLock() {
    }

    /** Etat du compte apres un echec. Une fois le verrou pose, le compteur repart de zero. */
    public record Failure(int failedAttempts, Instant lockedUntil) {

        public boolean locks() {
            return lockedUntil != null;
        }
    }

    public static boolean isLocked(Instant lockedUntil, Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public static Failure afterFailure(int previousFailures, Instant now) {
        int failures = previousFailures + 1;
        return failures >= MAX_FAILURES
                ? new Failure(0, now.plus(LOCK_DURATION))
                : new Failure(failures, null);
    }

    /** Minutes restantes, arrondies au-dessus : « 1 min » plutot que « 0 min ». */
    public static long minutesLeft(Instant lockedUntil, Instant now) {
        long seconds = Math.max(0, Duration.between(now, lockedUntil).toSeconds());
        return Math.max(1, (seconds + 59) / 60);
    }
}
