package ma.labeco.order;

import ma.labeco.common.security.DemoDataFlywayConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

/**
 * Commandes et cycle de vie
 *
 * <p>Les commandes de démonstration (db/demo) ne sont chargées qu'en
 * développement et en test ({@link DemoDataFlywayConfig}).
 */
@SpringBootApplication
@Import(DemoDataFlywayConfig.class)
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
