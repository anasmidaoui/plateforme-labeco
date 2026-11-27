package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.ConversionFailedException;
import org.springframework.mock.env.MockEnvironment;

/** Règle des données de démonstration, sans Flyway : quels emplacements, et quand refuser. */
class DemoDataTest {

    private static final List<String> SCHEMA = List.of("classpath:db/migration");

    private static MockEnvironment env(String environment, String demoData) {
        MockEnvironment env = new MockEnvironment();
        if (environment != null) {
            env.setProperty(DeploymentGuard.ENVIRONMENT_PROPERTY, environment);
        }
        if (demoData != null) {
            env.setProperty(DemoData.PROPERTY, demoData);
        }
        return env;
    }

    @Test
    void enDeveloppementEtEnTestLaDemonstrationEstChargeeCommeAvant() {
        for (String environment : new String[] {null, "development", "test"}) {
            DemoData.Plan plan = DemoData.plan(env(environment, null), SCHEMA);
            assertThat(plan.demo()).as(String.valueOf(environment)).isTrue();
            assertThat(plan.locations()).containsExactly("classpath:db/migration", DemoData.LOCATION);
        }
        // Une valeur vide (LABECO_DEMO_DATA= dans docker-compose) vaut « non précisé ».
        assertThat(DemoData.plan(env("development", ""), SCHEMA).demo()).isTrue();
    }

    @Test
    void enDeveloppementLabecoDemoDataFalseSEnPasseMemeSiFlywayLocationsLaNomme() {
        DemoData.Plan plan = DemoData.plan(env("development", "false"),
                List.of("classpath:db/migration", "classpath:db/demo"));
        assertThat(plan.demo()).isFalse();
        assertThat(plan.locations()).containsExactly("classpath:db/migration");
    }

    @Test
    void enDeveloppementUneDemonstrationDejaConfigureeNEstPasAjouteeDeuxFois() {
        DemoData.Plan plan = DemoData.plan(env("development", null),
                List.of("classpath:db/migration", "classpath:/db/demo/"));
        assertThat(plan.locations()).containsExactly("classpath:db/migration", "classpath:/db/demo/");
    }

    @Test
    void enProductionLaDemonstrationNEstJamaisChargee() {
        for (String environment : new String[] {"production", "recette"}) {
            DemoData.Plan plan = DemoData.plan(env(environment, null), SCHEMA);
            assertThat(plan.demo()).as(environment).isFalse();
            assertThat(plan.locations()).containsExactly("classpath:db/migration");
        }
        assertThat(DemoData.plan(env("production", "false"), SCHEMA).demo()).isFalse();
    }

    @Test
    void enProductionLaDemanderParLabecoDemoDataBloqueLeDemarrage() {
        assertThatThrownBy(() -> DemoData.plan(env("production", "true"), SCHEMA))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LABECO_DEMO_DATA vaut true")
                .hasMessageContaining("LABECO_ENVIRONMENT=production");
    }

    @Test
    void enProductionDbDemoDansFlywayLocationsBloqueLeDemarrageQuelQueSoitSonPrefixe() {
        for (String demo : new String[] {"classpath:db/demo", "classpath:/db/demo/", "filesystem:/opt/labeco/db/demo",
                "CLASSPATH:DB/DEMO"}) {
            assertThatThrownBy(() -> DemoData.plan(env("production", null), List.of("classpath:db/migration", demo)))
                    .as(demo)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("FLYWAY_LOCATIONS");
        }
    }

    @Test
    void uneValeurIllisibleDeLabecoDemoDataBloqueLeDemarrage() {
        assertThatThrownBy(() -> DemoData.plan(env("production", "oui"), SCHEMA))
                .isInstanceOf(ConversionFailedException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void seulsLesCheminsTerminesParDbDemoSontDeLaDemonstration() {
        assertThat(DemoData.isDemoLocation("classpath:db/demo")).isTrue();
        assertThat(DemoData.isDemoLocation("filesystem:C:\\labeco\\db\\demo")).isTrue();
        assertThat(DemoData.isDemoLocation("classpath:db/migration")).isFalse();
        assertThat(DemoData.isDemoLocation("classpath:db/demo-ancienne")).isFalse();
        assertThat(DemoData.isDemoLocation("classpath:db/demonstration")).isFalse();
        assertThat(DemoData.isDemoLocation(null)).isFalse();
    }
}
