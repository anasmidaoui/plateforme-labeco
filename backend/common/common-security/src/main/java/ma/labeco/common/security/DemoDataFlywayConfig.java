package ma.labeco.common.security;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.pattern.ValidatePattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Applique la règle de {@link DemoData} à Flyway, chez un service qui a des
 * migrations de démonstration (identity-service, order-service), importée par
 * sa classe d'application ({@code @Import}).
 *
 * <p>Le réglage s'applique quand Spring Boot construit Flyway, avant toute
 * migration : en production, une configuration qui demande la démonstration
 * arrête le service sans avoir touché à la base.
 *
 * <p>Sans la démonstration, une base qui l'a déjà reçue (V1000… dans son
 * historique) garde ces migrations dans flyway_schema_history, absentes de
 * l'application. Tant que leur numéro dépasse celui des migrations
 * ordinaires, Flyway les classe « futures » et les ignore de lui-même ; dès
 * qu'une migration ordinaire les dépassera (V1500…), il les dirait
 * « manquantes » et refuserait de démarrer. Elles sont donc tolérées
 * ({@value #IGNORE_MISSING}) : rien n'est rejoué ni annulé, les lignes déjà
 * créées restent en base (voir la procédure de désactivation des comptes de
 * démonstration, identity-service/ops).
 */
@Configuration(proxyBeanMethods = false)
public class DemoDataFlywayConfig {

    private static final Logger log = LoggerFactory.getLogger(DemoDataFlywayConfig.class);

    /** Migrations appliquées mais absentes de l'application : celles de db/demo, sans la démonstration. */
    static final String IGNORE_MISSING = "*:missing";

    @Bean
    FlywayConfigurationCustomizer demoDataMigrations(Environment environment) {
        return configuration -> apply(configuration, environment);
    }

    static void apply(FluentConfiguration configuration, Environment environment) {
        List<String> configured = Arrays.stream(configuration.getLocations()).map(Location::getDescriptor).toList();
        DemoData.Plan plan = DemoData.plan(environment, configured);
        configuration.locations(plan.locations().toArray(String[]::new));
        if (plan.demo()) {
            log.warn("Donnees de demonstration chargees ({}) : comptes au mot de passe public. "
                    + "LABECO_ENVIRONMENT={}, toleree en developpement et en test seulement.",
                    DemoData.LOCATION, DeploymentGuard.environmentName(environment));
            return;
        }
        configuration.ignoreMigrationPatterns(Stream.concat(
                        Arrays.stream(configuration.getIgnoreMigrationPatterns()),
                        Stream.of(ValidatePattern.fromPattern(IGNORE_MISSING)))
                .toArray(ValidatePattern[]::new));
        log.info("Donnees de demonstration non chargees : migrations {}", plan.locations());
    }
}
