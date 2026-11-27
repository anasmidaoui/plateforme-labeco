package ma.labeco.common.security;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.core.env.Environment;

/**
 * Données de démonstration, chargées par Flyway depuis {@value #LOCATION} :
 * les comptes admin@labeco.ma et client@labeco.ma (mot de passe publié dans
 * le dépôt) d'identity-service, les commandes fictives d'order-service.
 *
 * <p>La règle, en un seul endroit pour tous les services qui en ont :
 * <ul>
 *   <li>développement et test ({@link DeploymentGuard#isDevelopmentOrTest}) :
 *       chargées d'office, comme avant ; {@code LABECO_DEMO_DATA=false} s'en
 *       passe ;</li>
 *   <li>partout ailleurs (production, recette, faute de frappe) : jamais
 *       chargées. Les demander — {@code LABECO_DEMO_DATA=true}, ou
 *       {@code classpath:db/demo} dans {@code FLYWAY_LOCATIONS} — bloque le
 *       démarrage avant toute migration ({@link DeploymentGuard#requireNoDemoData}).</li>
 * </ul>
 * Sans dépendance à Flyway : {@link DemoDataFlywayConfig} l'applique à sa
 * configuration.
 */
public final class DemoData {

    /** Emplacement Flyway des migrations de démonstration, dans chaque service qui en a. */
    public static final String LOCATION = "classpath:db/demo";

    /** Variable d'environnement LABECO_DEMO_DATA, par liaison souple de Spring : true, false ou absente. */
    public static final String PROPERTY = "labeco.demo-data";

    /** Ce que Flyway chargera : ses emplacements, et si la démonstration en fait partie. */
    public record Plan(List<String> locations, boolean demo) {

        public Plan {
            locations = List.copyOf(locations);
        }
    }

    private DemoData() {
    }

    /**
     * @param configured emplacements configurés (spring.flyway.locations, FLYWAY_LOCATIONS)
     * @throws IllegalStateException hors développement et test, si la démonstration est demandée
     */
    public static Plan plan(Environment environment, List<String> configured) {
        Boolean requested = environment.getProperty(PROPERTY, Boolean.class);
        boolean configuredDemo = configured.stream().anyMatch(DemoData::isDemoLocation);

        if (!DeploymentGuard.isDevelopmentOrTest(environment)) {
            if (Boolean.TRUE.equals(requested)) {
                DeploymentGuard.requireNoDemoData(environment, "LABECO_DEMO_DATA vaut true");
            }
            if (configuredDemo) {
                DeploymentGuard.requireNoDemoData(environment,
                        "FLYWAY_LOCATIONS (spring.flyway.locations) contient " + LOCATION);
            }
            return new Plan(configured, false);
        }
        if (Boolean.FALSE.equals(requested)) {
            return new Plan(configured.stream().filter(location -> !isDemoLocation(location)).toList(), false);
        }
        if (configuredDemo) {
            return new Plan(configured, true);
        }
        List<String> locations = new ArrayList<>(configured);
        locations.add(LOCATION);
        return new Plan(locations, true);
    }

    /**
     * Vrai pour tout emplacement dont le chemin se termine par db/demo, quel que
     * soit son préfixe : classpath:db/demo, classpath:/db/demo/,
     * filesystem:/opt/labeco/db/demo.
     */
    static boolean isDemoLocation(String location) {
        if (location == null) {
            return false;
        }
        String path = location.trim().replace('\\', '/');
        int prefix = path.indexOf(':');
        if (prefix >= 0) {
            path = path.substring(prefix + 1);
        }
        path = path.replaceAll("^/+|/+$", "").toLowerCase(Locale.ROOT);
        return path.equals("db/demo") || path.endsWith("/db/demo");
    }
}
