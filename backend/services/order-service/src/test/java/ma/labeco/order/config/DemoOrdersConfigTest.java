package ma.labeco.order.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import ma.labeco.common.security.DemoDataFlywayConfig;
import ma.labeco.order.OrderServiceApplication;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;

/**
 * Les commandes de démonstration d'order-service selon LABECO_ENVIRONMENT,
 * avec le vrai application.yml du service. Aucune migration n'est lancée :
 * voir DemoDataFlywayConfigTest (common-security) pour leur exécution réelle.
 */
class DemoOrdersConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(FlywayAutoConfiguration.class))
            .withUserConfiguration(DemoDataFlywayConfig.class, NoMigration.class)
            .withPropertyValues("spring.flyway.url=jdbc:postgresql://127.0.0.1:1/aucune-base",
                    "spring.flyway.user=personne");

    @Configuration(proxyBeanMethods = false)
    static class NoMigration {

        @Bean
        FlywayMigrationStrategy noMigration() {
            return flyway -> {
            };
        }
    }

    private static List<String> locations(AssertableApplicationContext context) {
        return Arrays.stream(context.getBean(Flyway.class).getConfiguration().getLocations())
                .map(Location::getDescriptor).toList();
    }

    @Test
    void leServiceImporteLaRegleDesDonneesDeDemonstration() {
        assertThat(OrderServiceApplication.class.getAnnotation(Import.class).value())
                .contains(DemoDataFlywayConfig.class);
        assertThat(new ClassPathResource("db/demo/V1000__demo_orders.sql").exists()).isTrue();
    }

    @Test
    void enDeveloppementLesCommandesDeDemonstrationSontChargees() {
        runner.withPropertyValues("labeco.environment=development").run(context -> {
            assertThat(context).hasNotFailed();
            // Flyway trie ses emplacements ; l'ordre d'application vient des numéros de version.
            assertThat(locations(context)).containsExactlyInAnyOrder("classpath:db/migration", "classpath:db/demo");
        });
    }

    @Test
    void enProductionLaValeurParDefautNeChargeQueLeSchema() {
        runner.withPropertyValues("labeco.environment=production").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(locations(context)).containsExactly("classpath:db/migration");
        });
    }

    @Test
    void enProductionLaDemonstrationDemandeeEmpecheLeDemarrage() {
        runner.withPropertyValues("labeco.environment=production",
                        "FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/demo")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("labeco.environment=production", "LABECO_DEMO_DATA=true")
                .run(context -> assertThat(context).hasFailed());
    }
}
