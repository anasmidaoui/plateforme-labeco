package ma.labeco.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class LoginLockTest {

    private static final Instant NOW = Instant.parse("2026-10-06T10:00:00Z");

    @Test
    void quatreEchecsNeVerrouillentPas() {
        LoginLock.Failure failure = LoginLock.afterFailure(3, NOW);

        assertThat(failure.locks()).isFalse();
        assertThat(failure.failedAttempts()).isEqualTo(4);
    }

    @Test
    void leCinquiemeEchecVerrouillePourUnQuartDHeureEtRemetLeCompteurAZero() {
        LoginLock.Failure failure = LoginLock.afterFailure(4, NOW);

        assertThat(failure.locks()).isTrue();
        assertThat(failure.lockedUntil()).isEqualTo(NOW.plus(LoginLock.LOCK_DURATION));
        assertThat(failure.failedAttempts()).isZero();
    }

    @Test
    void leVerrouTombeASonEcheance() {
        Instant until = NOW.plusSeconds(60);

        assertThat(LoginLock.isLocked(until, NOW)).isTrue();
        assertThat(LoginLock.isLocked(until, until)).isFalse();
        assertThat(LoginLock.isLocked(null, NOW)).isFalse();
    }

    @Test
    void annonceLesMinutesRestantesArrondiesAuDessus() {
        assertThat(LoginLock.minutesLeft(NOW.plusSeconds(15 * 60), NOW)).isEqualTo(15);
        assertThat(LoginLock.minutesLeft(NOW.plusSeconds(61), NOW)).isEqualTo(2);
        assertThat(LoginLock.minutesLeft(NOW.plusSeconds(5), NOW)).isEqualTo(1);
    }
}
