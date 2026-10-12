package ma.labeco.cart.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CartConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
