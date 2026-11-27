package ma.labeco.identity.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import ma.labeco.common.security.DeploymentGuard;
import ma.labeco.common.security.ServiceCredentials;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Services autorisés à demander un jeton, et leur secret de développement. */
class ServiceClientRegistryTest {

    /** Coût réduit pour la vitesse des tests ; la vérification est la même. */
    private static final BCryptPasswordEncoder PASSWORDS = new BCryptPasswordEncoder(4);

    private static MockEnvironment environment(String name) {
        MockEnvironment environment = new MockEnvironment();
        if (name != null) {
            environment.setProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, name);
        }
        return environment;
    }

    @Test
    void enDeveloppementUnServiceSansHachageAcceptesSonSecretDeDeveloppement() {
        ServiceClientRegistry registry = new ServiceClientRegistry(Map.of("catalog-service", ""), PASSWORDS,
                environment(null));

        String hash = registry.loadUserByUsername("catalog-service").getPassword();

        assertThat(PASSWORDS.matches(ServiceCredentials.developmentSecret("catalog-service"), hash)).isTrue();
        // Tous les appelants de la matrice, et eux seulement.
        assertThat(registry.clientIds()).containsExactlyInAnyOrder("catalog-service", "order-service");
        assertThatThrownBy(() -> registry.loadUserByUsername("billing-service"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void horsDeveloppementUnServiceSansHachageNObtientRien() {
        ServiceClientRegistry registry = new ServiceClientRegistry(Map.of("catalog-service", ""), PASSWORDS,
                environment("production"));

        assertThat(registry.clientIds()).isEmpty();
    }

    @Test
    void horsDeveloppementLeHachageDuSecretDeDeveloppementBloqueLeDemarrage() {
        String devHash = PASSWORDS.encode(ServiceCredentials.developmentSecret("catalog-service"));

        assertThatThrownBy(() -> new ServiceClientRegistry(Map.of("catalog-service", devHash), PASSWORDS,
                environment("production")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("catalog-service")
                .hasMessageNotContaining(devHash);
    }

    @Test
    void unVraiHachageEstRetenuPartout() {
        String hash = PASSWORDS.encode("un-vrai-secret-tire-au-hasard-0123456789");

        ServiceClientRegistry registry = new ServiceClientRegistry(Map.of("catalog-service", hash), PASSWORDS,
                environment("production"));

        assertThat(registry.loadUserByUsername("catalog-service").getPassword()).isEqualTo(hash);
    }

    @Test
    void unHachageMalFormeOuUnServiceHorsMatriceBloqueLeDemarrage() {
        assertThatThrownBy(() -> new ServiceClientRegistry(Map.of("catalog-service", "secret-en-clair"),
                PASSWORDS, environment(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("secret-en-clair");
        String hash = PASSWORDS.encode("x");
        assertThatThrownBy(() -> new ServiceClientRegistry(Map.of("billing-service", hash), PASSWORDS,
                environment(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("billing-service");
    }

    /** Valeurs FICTIVES, propres à ce test. */
    private static final String OLD_SECRET = "ancien-secret-9f2c4e71b8a05d36c1e4f7"; // gitleaks:allow
    private static final String NEW_SECRET = "nouveau-secret-4b1d9e07c3a2f856e9d0"; // gitleaks:allow

    /** Le chemin réel de POST /oauth2/token : DaoAuthenticationProvider et l'encodeur de rotation. */
    private static ProviderManager authentication(ServiceClientRegistry registry) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(registry);
        provider.setPasswordEncoder(ServiceClientRegistry.rotationAware(PASSWORDS));
        return new ProviderManager(provider);
    }

    private static boolean authenticates(ProviderManager manager, String clientId, String secret) {
        try {
            return manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(clientId, secret))
                    .isAuthenticated();
        } catch (BadCredentialsException e) {
            return false;
        }
    }

    @Test
    void pendantUneRotationLAncienEtLeNouveauSecretSontAcceptesPuisLAncienSeulementRetire() {
        String oldHash = PASSWORDS.encode(OLD_SECRET);
        String newHash = PASSWORDS.encode(NEW_SECRET);

        // Étape 1 : fichier de hachages à deux lignes, le nouveau d'abord.
        ProviderManager during = authentication(new ServiceClientRegistry(
                Map.of("catalog-service", newHash + "\n" + oldHash + "\n"), PASSWORDS, environment("production")));
        assertThat(authenticates(during, "catalog-service", OLD_SECRET)).isTrue();
        assertThat(authenticates(during, "catalog-service", NEW_SECRET)).isTrue();
        assertThat(authenticates(during, "catalog-service", "autre-secret-0123456789abcdef")).isFalse();

        // Étape 3 : l'ancien hachage retiré, l'ancien secret ne passe plus.
        ProviderManager after = authentication(new ServiceClientRegistry(
                Map.of("catalog-service", newHash), PASSWORDS, environment("production")));
        assertThat(authenticates(after, "catalog-service", NEW_SECRET)).isTrue();
        assertThat(authenticates(after, "catalog-service", OLD_SECRET)).isFalse();
    }

    @Test
    void plusDeDeuxHachagesPourUnServiceBloquentLeDemarrage() {
        String hash = PASSWORDS.encode(NEW_SECRET);
        assertThatThrownBy(() -> new ServiceClientRegistry(Map.of("catalog-service", hash + "\n" + hash + "\n" + hash),
                PASSWORDS, environment("production")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("2 hachages au plus")
                .hasMessageNotContaining(hash);
    }

    @Test
    void horsDeveloppementDeuxServicesQuiPartagentUnHachageBloquentLeDemarrage() {
        String shared = PASSWORDS.encode(NEW_SECRET);
        assertThatThrownBy(() -> new ServiceClientRegistry(
                Map.of("catalog-service", shared, "order-service", shared), PASSWORDS, environment("production")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("partagent le meme hachage")
                .hasMessageNotContaining(shared);
    }

    @Test
    void unSecretPresenteVideOuNulNePassePas() {
        ProviderManager manager = authentication(new ServiceClientRegistry(
                Map.of("catalog-service", PASSWORDS.encode(NEW_SECRET)), PASSWORDS, environment("production")));
        assertThat(authenticates(manager, "catalog-service", "")).isFalse();
        assertThat(ServiceClientRegistry.rotationAware(PASSWORDS).matches(null, "x")).isFalse();
    }
}
