package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.RestClient;

/** Réglages partagés du client de jetons des services appelants (catalog, order). */
class ServiceTokenSettingsTest {

    @Test
    void laVariableDuSecretSeDeduitDuNomDuService() {
        assertThat(ServiceTokenSettings.secretVariable("order-service")).isEqualTo("ORDER_SERVICE_SECRET");
        assertThat(ServiceTokenSettings.secretVariable("catalog-service")).isEqualTo("CATALOG_SERVICE_SECRET");
    }

    @Test
    void lesDelaisOntDesValeursParDefautEtLeSecretNApparaitJamais() {
        ServiceTokenSettings settings = new ServiceTokenSettings(" ", "un-secret-tres-long-0123456789", null, null, null);

        assertThat(settings.clientId()).isNull();
        assertThat(settings.renewBefore()).isEqualTo(ServiceTokenClient.DEFAULT_RENEW_BEFORE);
        assertThat(settings.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(settings.readTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThat(settings.toString()).doesNotContain("un-secret-tres-long");
    }

    @Test
    void sansIdentiteConfigureeLeServiceSePresenteSousSonNom() {
        MockEnvironment production = new MockEnvironment()
                .withProperty("spring.application.name", "order-service")
                .withProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, "production");
        ServiceTokenSettings withoutSecret = new ServiceTokenSettings(null, null, null, null, null);

        // Le nom du service désigne aussi la variable de son secret, exigée en production.
        assertThatThrownBy(() -> withoutSecret.client(RestClient.builder(), "http://identity:8081", production))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ORDER_SERVICE_SECRET");
        assertThatThrownBy(() -> withoutSecret.client(RestClient.builder(), "http://identity:8081",
                new MockEnvironment()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("client-id");
    }
}
