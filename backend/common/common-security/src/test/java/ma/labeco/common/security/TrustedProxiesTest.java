package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.web.embedded.EmbeddedWebServerFactoryCustomizerAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.StandardEnvironment;

/**
 * En-têtes du relais (X-Forwarded-*) : appliqués seulement s'ils viennent du
 * proxy autorisé. Vérifié sur un vrai Tomcat embarqué, avec la configuration
 * réelle de Spring Boot (RemoteIpValve), le client étant 127.0.0.1.
 */
class TrustedProxiesTest {

    /** Requête « transmise par nginx » : HTTPS côté navigateur, visiteur 203.0.113.7. */
    private static String call(ConfigurableApplicationContext context) throws Exception {
        int port = ((WebServerApplicationContext) context).getWebServer().getPort();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo"))
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-For", "203.0.113.7")
                .header("X-Forwarded-Host", "boutique.labeco.test")
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body();
    }

    private static ConfigurableApplicationContext start(String... arguments) {
        SpringApplication application = new SpringApplication(EchoApplication.class);
        application.setWebApplicationType(WebApplicationType.SERVLET);
        String[] all = new String[arguments.length + 2];
        all[0] = "--server.port=0";
        all[1] = "--labeco.environment=test";
        System.arraycopy(arguments, 0, all, 2, arguments.length);
        return application.run(all);
    }

    @Test
    void enTetesDuProxyAutoriseAppliques() throws Exception {
        // Le client du test est 127.0.0.1 : ici, c'est lui « nginx ».
        try (ConfigurableApplicationContext context = start("--LABECO_TRUSTED_PROXIES=127.0.0.1")) {
            assertThat(call(context)).isEqualTo("https|true|203.0.113.7|boutique.labeco.test|443");
        }
    }

    @Test
    void sansReglageSeuleLaBoucleLocaleEstCrue() throws Exception {
        try (ConfigurableApplicationContext context = start()) {
            assertThat(call(context)).isEqualTo("https|true|203.0.113.7|boutique.labeco.test|443");
        }
    }

    @Test
    void enTetesForgesParUnAutreConteneurIgnores() throws Exception {
        // 127.0.0.1 fait partie des adresses privées que Spring Boot croit par
        // défaut : ici, seul nginx (10.231.240.10) est cru, la requête reste
        // telle qu'elle est arrivée (HTTP, adresse réelle, hôte réel).
        try (ConfigurableApplicationContext context = start("--LABECO_TRUSTED_PROXIES=10.231.240.10")) {
            String port = String.valueOf(((WebServerApplicationContext) context).getWebServer().getPort());
            assertThat(call(context)).isEqualTo("http|false|127.0.0.1|127.0.0.1|" + port);
        }
    }

    @Test
    void reglageExpliciteDeTomcatGardeLaPriorite() throws Exception {
        try (ConfigurableApplicationContext context = start("--LABECO_TRUSTED_PROXIES=10.231.240.10",
                "--server.tomcat.remoteip.internal-proxies=127\\.0\\.0\\.1")) {
            assertThat(call(context)).startsWith("https|true|203.0.113.7|");
        }
    }

    @Test
    void plageNomOuJokerRefusesAuDemarrage() {
        for (String value : new String[] {"10.0.0.0/8", "nginx", "*", "10.231.240.*", "fe80::1%eth0", "300.1.1.1"}) {
            assertThatThrownBy(() -> start("--LABECO_TRUSTED_PROXIES=" + value))
                    .as(value)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("LABECO_TRUSTED_PROXIES invalide");
        }
    }

    @Test
    void motifReconnaitExactementLesAdresses() {
        Pattern pattern = Pattern.compile(TrustedProxies.internalProxiesPattern("10.231.240.10, ::1"));
        assertThat(pattern.matcher("10.231.240.10").matches()).isTrue();
        assertThat(pattern.matcher("0:0:0:0:0:0:0:1").matches()).isTrue();
        assertThat(pattern.matcher("::1").matches()).isTrue();
        // Le point n'est pas un joker, et pas d'adresse voisine.
        assertThat(pattern.matcher("10x231x240x10").matches()).isFalse();
        assertThat(pattern.matcher("10.231.240.100").matches()).isFalse();
        assertThat(pattern.matcher("10.231.240.1").matches()).isFalse();
        assertThat(pattern.matcher("172.18.0.5").matches()).isFalse();
    }

    @Test
    void valeurVideEgaleBoucleLocale() {
        StandardEnvironment environment = new StandardEnvironment();
        new TrustedProxies().postProcessEnvironment(environment, null);
        assertThat(environment.getProperty("server.forward-headers-strategy")).isEqualTo("native");
        assertThat(environment.getProperty("server.tomcat.remoteip.internal-proxies"))
                .isEqualTo(TrustedProxies.internalProxiesPattern(TrustedProxies.DEFAULT));
    }

    @SpringBootConfiguration
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class,
            EmbeddedWebServerFactoryCustomizerAutoConfiguration.class})
    static class EchoApplication {

        /** Ce que l'application voit de la requête, après la valve de Tomcat. */
        @Bean
        ServletRegistrationBean<HttpServlet> echo() {
            HttpServlet servlet = new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                    response.getWriter().write(request.getScheme() + "|" + request.isSecure() + "|"
                            + request.getRemoteAddr() + "|" + request.getServerName() + "|" + request.getServerPort());
                }
            };
            return new ServletRegistrationBean<>(servlet, "/echo");
        }
    }
}
