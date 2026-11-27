package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Vraies migrations Flyway (base H2 en mémoire), au démarrage d'un contexte
 * Spring Boot : la démonstration (db/demo, V1000) selon LABECO_ENVIRONMENT.
 * Mêmes réglages Flyway que les services : out-of-order, schéma seul par
 * défaut (classpath:db/migration).
 */
class DemoDataFlywayConfigTest {

    private static ApplicationContextRunner runner(String database, String... properties) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class,
                        FlywayAutoConfiguration.class))
                .withUserConfiguration(DemoDataFlywayConfig.class)
                .withPropertyValues("spring.datasource.url=" + url(database),
                        "spring.flyway.locations=classpath:db/migration",
                        "spring.flyway.out-of-order=true")
                .withPropertyValues(properties);
    }

    private static String newDatabase() {
        return "demo-" + UUID.randomUUID();
    }

    /** La base survit à la fermeture du contexte : un second démarrage la retrouve. */
    private static String url(String database) {
        return "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
    }

    private static List<String> emails(String database) throws SQLException {
        return strings(database, "SELECT email FROM app_user ORDER BY id");
    }

    private static List<String> appliedVersions(String database) throws SQLException {
        // Sans la ligne technique de création du schéma, qui n'a pas de version.
        return strings(database, "SELECT \"version\" FROM \"flyway_schema_history\" "
                + "WHERE \"success\" AND \"version\" IS NOT NULL ORDER BY \"installed_rank\"");
    }

    private static boolean hasHistory(String database) throws SQLException {
        return !strings(database, "SELECT table_name FROM information_schema.tables "
                + "WHERE LOWER(table_name) = 'flyway_schema_history'").isEmpty();
    }

    private static List<String> strings(String database, String sql) throws SQLException {
        // « sa », mot de passe vide : l'utilisateur sous lequel Spring Boot a créé la base H2.
        try (Connection connection = DriverManager.getConnection(url(database), "sa", "");
             ResultSet rows = connection.createStatement().executeQuery(sql)) {
            List<String> values = new ArrayList<>();
            while (rows.next()) {
                values.add(rows.getString(1));
            }
            return values;
        }
    }

    @Test
    void enDeveloppementLesComptesDeDemonstrationSontCreesCommeAvant() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=development").run(context -> assertThat(context).hasNotFailed());

        assertThat(appliedVersions(database)).containsExactly("1", "1000");
        assertThat(emails(database)).containsExactly("admin@labeco.ma", "client@labeco.ma",
                "responsable@laboratoire.example");
    }

    @Test
    void enTestAussi() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=test").run(context -> assertThat(context).hasNotFailed());

        assertThat(appliedVersions(database)).containsExactly("1", "1000");
    }

    @Test
    void enProductionAucunCompteDeDemonstrationNEstCree() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=production").run(context -> assertThat(context).hasNotFailed());

        assertThat(appliedVersions(database)).containsExactly("1");
        assertThat(emails(database)).containsExactly("responsable@laboratoire.example");
    }

    @Test
    void enProductionDbDemoDansFlywayLocationsBloqueLeDemarrageAvantToucherLaBase() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=production",
                "spring.flyway.locations=classpath:db/migration,classpath:db/demo")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("FLYWAY_LOCATIONS")
                            .hasMessageContaining("production");
                });

        assertThat(hasHistory(database)).as("aucune migration lancee").isFalse();
    }

    @Test
    void enProductionLabecoDemoDataTrueBloqueLeDemarrageAvantToucherLaBase() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=production", "labeco.demo-data=true")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("LABECO_DEMO_DATA");
                });

        assertThat(hasHistory(database)).as("aucune migration lancee").isFalse();
    }

    @Test
    void enDeveloppementLabecoDemoDataFalseSEnPasse() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=development", "labeco.demo-data=false")
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(appliedVersions(database)).containsExactly("1");
    }

    /**
     * La base de production actuelle : elle a reçu la démonstration du temps où
     * elle était chargée par défaut. Passée en production, elle démarre, reçoit
     * les migrations nouvelles, et ne perd rien : ni l'historique, ni les
     * comptes de démonstration (à désactiver par ops/demo-accounts-disable.sql).
     */
    @Test
    void uneBaseQuiADejaRecuLaDemonstrationDemarreEnProductionSansRienPerdre() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=development").run(context -> assertThat(context).hasNotFailed());

        runner(database, "labeco.environment=production",
                "spring.flyway.locations=classpath:db/migration,classpath:db/migration-later")
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(appliedVersions(database)).containsExactly("1", "1000", "2");
        assertThat(emails(database)).contains("admin@labeco.ma", "client@labeco.ma");
    }

    /**
     * Le jour où une migration ordinaire dépassera V1000 (ici V1500), V1000
     * deviendra « manquante » pour Flyway : la production doit démarrer quand même.
     */
    @Test
    void uneMigrationNumeroteeAuDessusDeLaDemonstrationNeBloquePasLaProduction() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=development").run(context -> assertThat(context).hasNotFailed());

        runner(database, "labeco.environment=production",
                "spring.flyway.locations=classpath:db/migration,classpath:db/migration-after-demo")
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(appliedVersions(database)).containsExactly("1", "1000", "1500");
        assertThat(emails(database)).contains("admin@labeco.ma", "client@labeco.ma");
    }

    /** Témoin du cas précédent : sans DemoDataFlywayConfig, Flyway refuse de démarrer (V1000 « manquante »). */
    @Test
    void temoinSansLaConfigurationLaMigrationDeDemonstrationManquanteBloqueFlyway() throws SQLException {
        String database = newDatabase();
        runner(database, "labeco.environment=development").run(context -> assertThat(context).hasNotFailed());

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class,
                        FlywayAutoConfiguration.class))
                .withPropertyValues("spring.datasource.url=" + url(database),
                        "spring.flyway.locations=classpath:db/migration,classpath:db/migration-after-demo",
                        "spring.flyway.out-of-order=true")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(FlywayException.class)
                            .hasMessageContaining("1000");
                });
        assertThat(appliedVersions(database)).as("rien d'applique").containsExactly("1", "1000");
    }
}
