package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/** Secrets lus dans des fichiers montés (X_FILE -> X), comme les secrets Docker de /run/secrets/. */
class SecretFilesTest {

    /** Valeur FICTIVE, propre à ce test. */
    private static final String SECRET = "fichier-9f2c4e71b8a05d36c1e4f7a2"; // gitleaks:allow

    @TempDir
    Path dir;

    private Path secretFile(String name, String content) throws IOException {
        return Files.writeString(dir.resolve(name), content, StandardCharsets.UTF_8);
    }

    private static StandardEnvironment environment(Map<String, Object> variables) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                        variables));
        return environment;
    }

    @Test
    void leFichierDesigneParXFileFournitXSansLaFinDeLigne() throws IOException {
        Path file = secretFile("postgres_password", SECRET + "\n");
        StandardEnvironment env = environment(Map.of("DB_PASSWORD_FILE", file.toString()));

        new SecretFiles().postProcessEnvironment(env, null);

        assertThat(env.getProperty("DB_PASSWORD")).isEqualTo(SECRET);
        assertThat(env.getPropertySources().contains(SecretFiles.PROPERTY_SOURCE)).isTrue();
    }

    @Test
    void finsDeLigneWindowsEtMultiplesRetirees() throws IOException {
        for (String ending : new String[] {"\r\n\r\n", "\r", "\n\n"}) {
            Path file = secretFile("redis_password", SECRET + ending);
            StandardEnvironment env = environment(Map.of("REDIS_PASSWORD_FILE", file.toString()));
            new SecretFiles().postProcessEnvironment(env, null);
            assertThat(env.getProperty("REDIS_PASSWORD")).as(ending.replace("\r", "CR").replace("\n", "LF"))
                    .isEqualTo(SECRET);
        }
    }

    @Test
    void deuxHachagesSurDeuxLignesSontConservesPourLaRotation() throws IOException {
        Path file = secretFile("catalog_service_secret_hash", "hachage-nouveau\nhachage-ancien\n");
        StandardEnvironment env = environment(Map.of("CATALOG_SERVICE_SECRET_HASH_FILE", file.toString()));
        new SecretFiles().postProcessEnvironment(env, null);
        assertThat(env.getProperty("CATALOG_SERVICE_SECRET_HASH")).isEqualTo("hachage-nouveau\nhachage-ancien");
    }

    @Test
    void unFichierVideDonneUneValeurVide() throws IOException {
        Path file = secretFile("gemini_api_key", "");
        StandardEnvironment env = environment(Map.of("GEMINI_API_KEY_FILE", file.toString()));
        new SecretFiles().postProcessEnvironment(env, null);
        assertThat(env.getProperty("GEMINI_API_KEY")).isEmpty();
    }

    @Test
    void uneVariableEnClairGardeLaPrioriteEnDeveloppement() throws IOException {
        Path file = secretFile("gemini_api_key", "");
        StandardEnvironment env = environment(Map.of("GEMINI_API_KEY_FILE", file.toString(),
                "GEMINI_API_KEY", "cle-locale-de-developpement"));
        new SecretFiles().postProcessEnvironment(env, null);
        assertThat(env.getProperty("GEMINI_API_KEY")).isEqualTo("cle-locale-de-developpement");
    }

    @Test
    void seulsLesReglagesSensiblesConnusSontLus() throws IOException {
        Path file = secretFile("autre", SECRET);
        StandardEnvironment env = environment(Map.of("AUTRE_CHOSE_FILE", file.toString()));
        new SecretFiles().postProcessEnvironment(env, null);
        assertThat(env.getProperty("AUTRE_CHOSE")).isNull();
        assertThat(env.getPropertySources().contains(SecretFiles.PROPERTY_SOURCE)).isFalse();
    }

    @Test
    void unSecretMalMonteArreteLeServiceSansCiterDeContenu() {
        StandardEnvironment env = environment(Map.of("DB_PASSWORD_FILE", dir.resolve("absent").toString()));
        assertThatThrownBy(() -> new SecretFiles().postProcessEnvironment(env, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_PASSWORD_FILE")
                .hasMessageContaining("introuvable");
    }

    @Test
    void unFichierDemesureEstRefuseSansEtreLu() throws IOException {
        Path file = secretFile("trop_gros", "x".repeat((int) SecretFiles.MAX_BYTES + 1));
        StandardEnvironment env = environment(Map.of("DB_PASSWORD_FILE", file.toString()));
        assertThatThrownBy(() -> new SecretFiles().postProcessEnvironment(env, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("trop volumineux")
                .hasMessageNotContaining("xxxx");
    }

    @Test
    void unDossierALaPlaceDuFichierEstRefuse() {
        StandardEnvironment env = environment(Map.of("DB_PASSWORD_FILE", dir.toString()));
        assertThatThrownBy(() -> new SecretFiles().postProcessEnvironment(env, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_PASSWORD_FILE");
    }

    @Configuration(proxyBeanMethods = false)
    static class AnyService {
    }

    /**
     * Vrai démarrage : SecretFiles est chargé d'office (spring.factories) et
     * le placeholder ${DB_PASSWORD:…} des application.yml prend la valeur du
     * fichier ; en production, le mot de passe ainsi lu est contrôlé.
     */
    @Test
    void unVraiServiceLitSonMotDePasseDeBaseDansLeFichierEtLeControle() throws IOException {
        Path strong = secretFile("postgres_password", SECRET + "\n");
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AnyService.class)
                .web(WebApplicationType.NONE)
                .properties("labeco.environment=production",
                        "spring.datasource.url=jdbc:postgresql://postgres:5432/labeco_order",
                        "spring.datasource.password=${DB_PASSWORD:labeco}",
                        "DB_PASSWORD_FILE=" + strong)
                .run()) {
            assertThat(context.getEnvironment().getProperty("spring.datasource.password")).isEqualTo(SECRET);
        }

        Path weak = secretFile("postgres_password_faible", "labeco");
        assertThatThrownBy(() -> new SpringApplicationBuilder(AnyService.class)
                .web(WebApplicationType.NONE)
                .properties("labeco.environment=production",
                        "spring.datasource.url=jdbc:postgresql://postgres:5432/labeco_order",
                        "spring.datasource.password=${DB_PASSWORD:labeco}",
                        "DB_PASSWORD_FILE=" + weak)
                .run())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_PASSWORD")
                .hasMessageNotContaining(SECRET);
    }

    @Test
    void laSourceDesSecretsSePlaceJusteApresLesVariablesDEnvironnement() throws IOException {
        Path file = secretFile("postgres_password", SECRET);
        StandardEnvironment env = environment(Map.of("DB_PASSWORD_FILE", file.toString()));
        env.getPropertySources().addLast(new MapPropertySource("applicationYml", Map.of("DB_PASSWORD", "labeco")));
        new SecretFiles().postProcessEnvironment(env, null);
        // Le fichier l'emporte sur application.yml.
        assertThat(env.getProperty("DB_PASSWORD")).isEqualTo(SECRET);
    }
}
