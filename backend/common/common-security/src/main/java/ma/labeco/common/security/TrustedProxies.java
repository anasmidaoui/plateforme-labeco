package ma.labeco.common.security;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * En-têtes X-Forwarded-* acceptés seulement s'ils viennent du proxy autorisé :
 * le nginx de LabEco, seule entrée publique (HTTPS).
 *
 * <p>nginx termine TLS et relaie en HTTP sur le réseau Docker interne. Il
 * transmet au service le schéma d'origine (X-Forwarded-Proto: https), l'adresse
 * du visiteur (X-Forwarded-For) et l'hôte demandé (X-Forwarded-Host). Tomcat les
 * applique à la requête (RemoteIpValve) : {@code request.isSecure()},
 * {@code getScheme()} et {@code getRemoteAddr()} décrivent alors la connexion du
 * navigateur, non celle de nginx.
 *
 * <p>Par défaut, Spring Boot fait confiance à TOUTES les adresses privées
 * (10/8, 172.16/12, 192.168/16…) : n'importe quel conteneur du réseau interne
 * pourrait se déclarer « en HTTPS » ou se faire passer pour un autre visiteur.
 * Ici, seules les adresses de LABECO_TRUSTED_PROXIES (celle de nginx, fixée par
 * docker-compose.yml) sont crues ; sans valeur, seule la boucle locale l'est.
 * Les appels de service à service (catalog vers pricing…) ne viennent pas de
 * nginx : leurs en-têtes X-Forwarded-* sont ignorés.
 *
 * <p>Adresses exactes seulement (IPv4 ou IPv6), séparées par des virgules ou
 * des espaces : une plage, un nom d'hôte ou un joker arrêtent le démarrage.
 * Un réglage explicite de server.tomcat.remoteip.* (application.yml,
 * variable SERVER_TOMCAT_REMOTEIP_*) garde la priorité.
 *
 * <p>Sans rapport avec les clés RSA des jetons : ce sont les en-têtes du relais
 * HTTP, la signature des JWT n'en dépend pas (émetteur fixe, {@link JwtKeys#ISSUER}).
 */
public class TrustedProxies implements EnvironmentPostProcessor, Ordered {

    /** Variable d'environnement : adresses des proxys autorisés. */
    public static final String VARIABLE = "LABECO_TRUSTED_PROXIES";

    /** Sans réglage : la boucle locale seulement (développement, tests). */
    public static final String DEFAULT = "127.0.0.1,::1";

    static final String PROPERTY_SOURCE = "labecoTrustedProxies";

    private static final Pattern SEPARATOR = Pattern.compile("[\\s,]+");
    private static final String OCTET = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern IPV4 = Pattern.compile(OCTET + "(\\." + OCTET + "){3}");
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:]*:[0-9A-Fa-f:.]*");

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String configured = environment.getProperty(VARIABLE);
        String value = configured == null || configured.isBlank() ? DEFAULT : configured;
        // Ajoutée en dernier : un réglage server.tomcat.remoteip.* explicite l'emporte.
        environment.getPropertySources().addLast(new MapPropertySource(PROPERTY_SOURCE, properties(value)));
    }

    /** Réglages de Tomcat pour ces adresses de proxy. */
    static Map<String, Object> properties(String addresses) {
        Map<String, Object> properties = new LinkedHashMap<>();
        // « native » : Tomcat lui-même (RemoteIpValve), pour les contrôleurs comme
        // pour Spring Security.
        properties.put("server.forward-headers-strategy", "native");
        properties.put("server.tomcat.remoteip.internal-proxies", internalProxiesPattern(addresses));
        // Aucun proxy intermédiaire de confiance dans X-Forwarded-For : nginx
        // l'écrase avec l'adresse qu'il voit (labeco-proxy.conf).
        properties.put("server.tomcat.remoteip.trusted-proxies", "");
        properties.put("server.tomcat.remoteip.remote-ip-header", "X-Forwarded-For");
        properties.put("server.tomcat.remoteip.protocol-header", "X-Forwarded-Proto");
        properties.put("server.tomcat.remoteip.host-header", "X-Forwarded-Host");
        properties.put("server.tomcat.remoteip.port-header", "X-Forwarded-Port");
        return properties;
    }

    /**
     * Expression régulière de Tomcat (internal-proxies) qui reconnaît exactement
     * ces adresses, et aucune autre.
     */
    static String internalProxiesPattern(String addresses) {
        Set<String> alternatives = new LinkedHashSet<>();
        for (String address : addresses(addresses)) {
            for (String form : forms(address)) {
                alternatives.add(Pattern.quote(form));
            }
        }
        return String.join("|", alternatives);
    }

    static List<String> addresses(String addresses) {
        List<String> list = SEPARATOR.splitAsStream(addresses == null ? "" : addresses.trim())
                .filter(address -> !address.isEmpty())
                .toList();
        if (list.isEmpty()) {
            throw invalid(addresses, "aucune adresse");
        }
        return list;
    }

    /**
     * Formes sous lesquelles Tomcat présente cette adresse : telle quelle, et
     * pour IPv6 la forme développée de Java (0:0:0:0:0:0:0:1 pour ::1).
     */
    private static List<String> forms(String address) {
        if (IPV4.matcher(address).matches()) {
            return List.of(address);
        }
        if (IPV6.matcher(address).matches()) {
            try {
                // Adresse littérale (deux-points) : aucune résolution DNS.
                InetAddress parsed = InetAddress.getByName(address);
                if (parsed instanceof Inet6Address) {
                    return List.of(address.toLowerCase(java.util.Locale.ROOT), parsed.getHostAddress());
                }
            } catch (UnknownHostException e) {
                throw invalid(address, "adresse IPv6 illisible");
            }
        }
        throw invalid(address, "adresse IP exacte attendue (pas de plage, de nom ni de joker)");
    }

    private static IllegalStateException invalid(String value, String reason) {
        return new IllegalStateException(VARIABLE + " invalide (« " + value + " ») : " + reason
                + ". Exemple : " + VARIABLE + "=10.231.240.10 (adresse de nginx sur le réseau interne).");
    }
}
