package ma.labeco.identity;

import ma.labeco.common.security.DemoDataFlywayConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * Comptes laboratoires, utilisateurs, authentification
 *
 * <p>Les comptes de démonstration (db/demo) ne sont chargés qu'en
 * développement et en test ({@link DemoDataFlywayConfig}).
 */
@SpringBootApplication
@Import(DemoDataFlywayConfig.class)
public class IdentityServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdentityServiceApplication.class, args);
    }
}
