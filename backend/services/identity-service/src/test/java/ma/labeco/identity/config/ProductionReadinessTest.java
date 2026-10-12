package ma.labeco.identity.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionReadinessTest {

    private static MockEnvironment production() {
        return new MockEnvironment().withProperty("labeco.environment", "production");
    }

    @Test
    void reconnaitLesServeursDeDeveloppement() {
        assertThat(ProductionReadiness.isDevMailHost("mailpit")).isTrue();
        assertThat(ProductionReadiness.isDevMailHost("LOCALHOST")).isTrue();
        assertThat(ProductionReadiness.isDevMailHost("")).isTrue();
        assertThat(ProductionReadiness.isDevMailHost("smtp.labeco.ma")).isFalse();
    }

    @Test
    void exigeUneAdressePubliqueEnHttps() {
        assertThat(ProductionReadiness.isPublicUrl("https://www.labeco.ma")).isTrue();
        assertThat(ProductionReadiness.isPublicUrl("http://www.labeco.ma")).isFalse();
        assertThat(ProductionReadiness.isPublicUrl("https://localhost:8080")).isFalse();
        assertThat(ProductionReadiness.isPublicUrl("https://127.0.0.1")).isFalse();
        assertThat(ProductionReadiness.isPublicUrl("pas une adresse")).isFalse();
    }

    @Test
    void enDeveloppementLesValeursParDefautSontAcceptees() {
        assertThatCode(() -> new ProductionReadiness(new MockEnvironment(), "localhost", "http://localhost:4200"))
                .doesNotThrowAnyException();
    }

    @Test
    void enProductionMailpitBloqueLeDemarrage() {
        assertThatThrownBy(() -> new ProductionReadiness(production(), "mailpit", "https://www.labeco.ma"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIL_HOST");
    }

    @Test
    void enProductionUnLienVersLocalhostBloqueLeDemarrage() {
        assertThatThrownBy(() -> new ProductionReadiness(production(), "smtp.labeco.ma", "http://localhost:8080"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FRONT_URL");
    }

    @Test
    void enProductionUneConfigurationCompletePasse() {
        assertThatCode(() -> new ProductionReadiness(production(), "smtp.labeco.ma", "https://www.labeco.ma"))
                .doesNotThrowAnyException();
    }
}
