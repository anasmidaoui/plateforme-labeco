package ma.labeco.identity.mfa;

import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Clés de chiffrement du MFA, vérifiées au démarrage (absentes, de
 * développement, mal formées : refus hors development et test), et
 * rechiffrement des secrets après une rotation.
 */
@Configuration
@EnableConfigurationProperties(MfaProperties.class)
public class MfaConfig {

    private static final Logger log = LoggerFactory.getLogger(MfaConfig.class);

    @Bean
    TotpSecretCipher totpSecretCipher(MfaProperties properties, Environment environment) {
        TotpSecretCipher cipher = TotpSecretCipher.fromConfiguration(properties.encryptionKeys(), environment);
        log.info("MFA : secrets TOTP chiffres en AES-256-GCM, cle courante v{}", cipher.currentVersion());
        return cipher;
    }

    /**
     * Rotation : la nouvelle clé est en tête de MFA_ENCRYPTION_KEYS, l'ancienne
     * reste derrière. Au démarrage, chaque secret encore chiffré par une autre
     * clé est rechiffré par la clé courante ; le journal dit combien il en reste
     * (0 : l'ancienne clé peut être retirée). Ménage des étapes expirées au passage.
     */
    @Bean
    ApplicationRunner mfaKeyRotation(MfaRepository mfa, TotpSecretCipher cipher, SecurityEvents events, Clock clock) {
        return (ApplicationArguments args) -> {
            int resealed = 0;
            int failed = 0;
            for (MfaRepository.MfaState state : mfa.sealedWithOtherKey(cipher.currentVersion())) {
                try {
                    if (state.secret() != null && !cipher.isCurrent(state.secret().keyVersion())) {
                        resealed += reseal(state.userId(), state.secret(), cipher, mfa, false);
                    }
                    if (state.pending() != null && !cipher.isCurrent(state.pending().keyVersion())) {
                        resealed += reseal(state.userId(), state.pending(), cipher, mfa, true);
                    }
                } catch (IllegalStateException e) {
                    // Clé retirée trop tôt, ou chiffré altéré : jamais le secret dans le message.
                    failed++;
                    log.error("MFA : secret de l'utilisateur {} illisible pendant la rotation ({})",
                            state.userId(), e.getMessage());
                }
            }
            if (resealed > 0) {
                events.record(SecurityEvents.Type.KEY_ROTATED, null,
                        resealed + " secret(s) rechiffre(s) sous la cle v" + cipher.currentVersion(), null);
            }
            int remaining = mfa.sealedWithOtherKey(cipher.currentVersion()).size();
            if (remaining == 0) {
                log.info("MFA : tous les secrets sont chiffres par la cle v{}", cipher.currentVersion());
            } else {
                log.warn("MFA : {} compte(s) encore chiffre(s) par une ancienne cle ({} echec(s)) : ne pas la retirer",
                        remaining, failed);
            }
            mfa.purgeChallenges(clock.instant().minus(Duration.ofDays(1)));
        };
    }

    private static int reseal(long userId, TotpSecretCipher.Sealed sealed, TotpSecretCipher cipher, MfaRepository mfa,
                              boolean pending) {
        byte[] secret = cipher.open(userId, sealed);
        try {
            TotpSecretCipher.Sealed fresh = cipher.seal(userId, secret);
            return pending ? mfa.resealPending(userId, sealed.keyVersion(), fresh)
                    : mfa.reseal(userId, sealed.keyVersion(), fresh);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }
}
