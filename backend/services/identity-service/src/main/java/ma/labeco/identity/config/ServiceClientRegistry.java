package ma.labeco.identity.config;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import ma.labeco.common.security.DeploymentGuard;
import ma.labeco.common.security.ServiceCredentials;
import ma.labeco.common.security.ServicePermission;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Services autorisés à demander un jeton de service : leur identifiant
 * (client_id) et le hachage bcrypt de leur secret, fournis par l'environnement.
 * Aucun secret en clair n'est conservé par identity-service.
 *
 * <p>Présenté à Spring Security comme un {@link UserDetailsService} : la
 * vérification du secret est celle de DaoAuthenticationProvider (bcrypt, et le
 * même temps de réponse pour un client inconnu que pour un secret faux).
 * Volontairement pas un bean : il ne doit servir qu'au point d'émission des
 * jetons, jamais aux connexions des personnes.
 */
public final class ServiceClientRegistry implements UserDetailsService {

    /** Autorité d'un service authentifié par son secret, sur POST /oauth2/token seulement. */
    static final String CLIENT_ROLE = "SERVICE_CLIENT";

    /** Format d'un hachage bcrypt, tel que BCryptPasswordEncoder l'accepte. */
    private static final Pattern BCRYPT = Pattern.compile("\\$2[aby]?\\$\\d\\d\\$[./0-9A-Za-z]{53}");

    /**
     * Hachages acceptés pour un même service : le secret courant, plus le
     * suivant (ou le précédent) le temps d'une rotation sans coupure.
     */
    static final int MAX_HASHES_PER_CLIENT = 2;

    /** Séparateur des hachages d'un service : retour à la ligne (fichier secret), espace ou virgule. */
    private static final Pattern SEPARATOR = Pattern.compile("[\\s,]+");

    /** Hachages d'un service, rangés dans le « mot de passe » de son UserDetails. */
    private static final String STORED_SEPARATOR = "\n";

    private static final Logger log = LoggerFactory.getLogger(ServiceClientRegistry.class);

    private final Map<String, String> secretHashes;

    /**
     * @param configured  service -> hachage bcrypt de son secret, ou deux hachages (nouveau
     *                    et ancien) séparés par un retour à la ligne pendant une rotation ;
     *                    une valeur vide laisse le service sans accès, sauf en développement et
     *                    en test où son secret de développement est accepté
     * @param passwords   encodeur bcrypt d'identity-service
     * @param environment pour LABECO_ENVIRONMENT
     * @throws IllegalStateException pour un service absent de la matrice, un hachage mal formé, plus de
     *     {@value #MAX_HASHES_PER_CLIENT} hachages, ou, hors développement et test, le hachage du secret
     *     de développement ou un même hachage pour deux services (jamais la valeur citée)
     */
    public ServiceClientRegistry(Map<String, String> configured, PasswordEncoder passwords, Environment environment) {
        boolean development = DeploymentGuard.isDevelopmentOrTest(environment);
        Map<String, String> hashes = new TreeMap<>();
        Map<String, String> owners = new HashMap<>();
        configured.forEach((clientId, value) -> {
            if (value == null || value.isBlank()) {
                return;
            }
            if (ServicePermission.grantedTo(clientId).isEmpty()) {
                throw new IllegalStateException("labeco.service-tokens.clients : " + clientId
                        + " n'a aucune permission dans la matrice ServicePermission.");
            }
            List<String> clientHashes = Arrays.stream(SEPARATOR.split(value.trim()))
                    .filter(hash -> !hash.isBlank()).toList();
            if (clientHashes.size() > MAX_HASHES_PER_CLIENT) {
                throw new IllegalStateException("labeco.service-tokens.clients." + clientId + " : "
                        + MAX_HASHES_PER_CLIENT + " hachages au plus (secret courant et secret d'une rotation).");
            }
            for (String hash : clientHashes) {
                if (!BCRYPT.matcher(hash).matches()) {
                    throw new IllegalStateException("labeco.service-tokens.clients." + clientId
                            + " : hachage bcrypt attendu ($2a$, $2b$ ou $2y$), jamais le secret lui-meme.");
                }
                if (!development && passwords.matches(ServiceCredentials.developmentSecret(clientId), hash)) {
                    throw new IllegalStateException("labeco.service-tokens.clients." + clientId + " : hachage du "
                            + "secret de developpement, connu de tous, refuse hors developpement et test.");
                }
                String other = owners.putIfAbsent(hash, clientId);
                if (!development && other != null && !other.equals(clientId)) {
                    throw new IllegalStateException("labeco.service-tokens.clients : " + other + " et " + clientId
                            + " partagent le meme hachage ; chaque service doit avoir son propre secret.");
                }
            }
            if (clientHashes.size() > 1) {
                log.warn("Client de service {} : {} secrets acceptes (rotation en cours). Retirez l'ancien hachage "
                        + "une fois le service passe au nouveau secret.", clientId, clientHashes.size());
            }
            hashes.put(clientId, String.join(STORED_SEPARATOR, clientHashes));
        });
        for (String clientId : matrixClients()) {
            if (hashes.containsKey(clientId)) {
                continue;
            }
            if (development) {
                // Pour lancer le projet sans rien configurer, comme avec le secret JWT de développement.
                hashes.put(clientId, passwords.encode(ServiceCredentials.developmentSecret(clientId)));
                log.warn("Client de service {} : aucun hachage configure, son secret de developpement est "
                        + "accepte (developpement et test seulement).", clientId);
            } else {
                log.warn("Client de service {} : aucun hachage configure, il ne pourra pas obtenir de jeton.",
                        clientId);
            }
        }
        this.secretHashes = Map.copyOf(hashes);
    }

    /** Services qui figurent comme appelants dans la matrice ServicePermission. */
    static Set<String> matrixClients() {
        return ServicePermission.ALL.stream()
                .flatMap(permission -> permission.callers().stream())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Override
    public UserDetails loadUserByUsername(String clientId) {
        String hash = clientId == null ? null : secretHashes.get(clientId);
        if (hash == null) {
            throw new UsernameNotFoundException("Client de service inconnu.");
        }
        return User.withUsername(clientId).password(hash).roles(CLIENT_ROLE).build();
    }

    /** Services qui peuvent s'authentifier. */
    public Set<String> clientIds() {
        return secretHashes.keySet();
    }

    /**
     * Vérification du secret présenté contre CHACUN des hachages du service
     * (un seul en temps normal, deux pendant une rotation), avec le même
     * encodeur bcrypt. À donner à DaoAuthenticationProvider.
     */
    public static PasswordEncoder rotationAware(PasswordEncoder passwords) {
        return new PasswordEncoder() {
            @Override
            public String encode(CharSequence rawPassword) {
                return passwords.encode(rawPassword);
            }

            @Override
            public boolean matches(CharSequence rawPassword, String storedHashes) {
                if (rawPassword == null || storedHashes == null) {
                    return false;
                }
                boolean matched = false;
                // Tous les hachages sont essayés : la durée ne dit pas lequel a correspondu.
                for (String hash : storedHashes.split(STORED_SEPARATOR)) {
                    matched |= passwords.matches(rawPassword, hash);
                }
                return matched;
            }
        };
    }
}
