package ma.labeco.identity.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import ma.labeco.identity.domain.LoginLock;
import org.junit.jupiter.api.Test;

/** Frein aux essais de secrets répétés : seuils de LoginLock, comptés par adresse. */
class ClientAuthenticationThrottleTest {

    private static final class MovingClock extends Clock {

        private Instant now = Instant.parse("2026-11-22T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final MovingClock clock = new MovingClock();
    private final ClientAuthenticationThrottle throttle = new ClientAuthenticationThrottle(clock);

    private void fail(String address, int times) {
        for (int i = 0; i < times; i++) {
            throttle.failed(address);
        }
    }

    @Test
    void cinqEchecsBloquentLAdressePourQuinzeMinutesSansToucherLesAutres() {
        fail("10.0.0.1", LoginLock.MAX_FAILURES - 1);
        assertThat(throttle.isLocked("10.0.0.1")).isFalse();

        throttle.failed("10.0.0.1");

        assertThat(throttle.isLocked("10.0.0.1")).isTrue();
        assertThat(throttle.retryAfter("10.0.0.1")).isEqualTo(LoginLock.LOCK_DURATION);
        assertThat(throttle.isLocked("10.0.0.2")).isFalse();
        assertThat(throttle.retryAfter("10.0.0.2")).isZero();
    }

    @Test
    void leBlocageSeLeveApresSaDuree() {
        fail("10.0.0.1", LoginLock.MAX_FAILURES);

        clock.advance(LoginLock.LOCK_DURATION.plusSeconds(1));

        assertThat(throttle.isLocked("10.0.0.1")).isFalse();
    }

    @Test
    void uneReussiteEffaceLesEchecsPrecedents() {
        fail("10.0.0.1", LoginLock.MAX_FAILURES - 1);

        throttle.succeeded("10.0.0.1");
        throttle.failed("10.0.0.1");

        assertThat(throttle.isLocked("10.0.0.1")).isFalse();
    }

    @Test
    void desEchecsAnciensNeComptentPlus() {
        fail("10.0.0.1", LoginLock.MAX_FAILURES - 1);
        clock.advance(LoginLock.LOCK_DURATION.plusMinutes(1));

        throttle.failed("10.0.0.1");

        assertThat(throttle.isLocked("10.0.0.1")).isFalse();
    }
}
