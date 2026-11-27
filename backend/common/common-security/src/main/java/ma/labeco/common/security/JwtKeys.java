package ma.labeco.common.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

/**
 * Format des jetons LabEco, en un seul endroit : l'emetteur et les services qui
 * verifient ne peuvent pas diverger. Sans etat Spring, pour que les tests
 * signent et verifient exactement comme en production.
 *
 * <p>Deux categories de jetons, toutes deux signees RS256 par identity-service
 * avec sa cle privee, jamais interchangeables :
 * <ul>
 *   <li>session d'une personne : audience {@value #SESSION_AUDIENCE}, role
 *       client ou admin ({@link #sessionValidator()}) ;</li>
 *   <li>jeton de service : audience = le service appele, role service,
 *       permissions dans scope ({@link #serviceValidator(String)}, puis
 *       {@link ServiceAuthorization}).</li>
 * </ul>
 * Chaque verificateur exige sa categorie : une signature valide ne suffit pas.
 *
 * <p>RS256 seulement : aucun secret partage, aucun algorithme HMAC. Un service
 * qui verifie ne detient que des cles publiques et ne peut fabriquer aucun jeton.
 */
public final class JwtKeys {

    private static final Logger log = LoggerFactory.getLogger(JwtKeys.class);

    /** Emetteur inscrit dans chaque jeton, et exige a la verification. */
    public static final String ISSUER = "labeco-identity";

    /** « admin » ou « client » pour une personne, « service » pour un microservice. */
    public static final String ROLE_CLAIM = "role";
    /** Laboratoire du client (organization.id d'identity-service) ; absent pour un admin. */
    public static final String ORG_CLAIM = "org";
    public static final String EMAIL_CLAIM = "email";

    /** Role d'un administrateur LabEco (console). */
    public static final String ADMIN_ROLE = "admin";

    /**
     * Methodes d'authentification de la session (RFC 8176, claim standard
     * d'OpenID Connect) : « pwd » mot de passe, « otp » code a usage unique
     * (TOTP ou code de recuperation), « mfa » plusieurs facteurs.
     */
    public static final String AMR_CLAIM = "amr";
    public static final String AMR_PASSWORD = "pwd";
    public static final String AMR_ONE_TIME_PASSWORD = "otp";
    public static final String AMR_MULTI_FACTOR = "mfa";

    /** Instant de l'authentification (OpenID Connect), en secondes : distinct de iat pour un jeton reemis. */
    public static final String AUTH_TIME_CLAIM = "auth_time";

    /** Tolerance d'horloge entre identity-service et les services qui verifient, comme pour exp. */
    static final Duration CLOCK_SKEW = Duration.ofSeconds(60);

    /**
     * Role d'un microservice. identity-service ne l'attribue jamais a un compte :
     * un client ne peut pas l'obtenir, meme en appelant un service en direct.
     */
    public static final String SERVICE_ROLE = "service";

    /**
     * Roles d'une personne, ceux des deux espaces de connexion d'identity-service
     * (LoginSpace : boutique -> client, console -> admin). Tout autre role, et
     * d'abord « service », est refuse sur une session.
     */
    public static final Set<String> SESSION_ROLES = Set.of("client", "admin");

    /**
     * Audience de toute session : l'API LabEco, c'est-a-dire chacun des services
     * qu'une personne appelle — une session circule de service en service
     * (catalog -> order, catalog -> identity, billing -> order). Jamais celle
     * d'un jeton de service, dont l'audience nomme UN service
     * ({@link ServicePermission}).
     */
    public static final String SESSION_AUDIENCE = "labeco-api";

    /**
     * Permissions d'un jeton de service ({@link ServicePermission}) : claim
     * standard « scope », valeurs separees par des espaces (RFC 6749 §3.3,
     * RFC 9068 §2.2.3). Un jeton de session n'en porte pas.
     */
    public static final String SCOPE_CLAIM = "scope";

    /** Seul algorithme de signature accepte : asymetrique, la cle de verification ne sait pas signer. */
    public static final SignatureAlgorithm ALGORITHM = SignatureAlgorithm.RS256;

    private JwtKeys() {
    }

    // --- RS256 ---------------------------------------------------------------

    /**
     * Signature par identity-service, sessions et jetons de service. Le kid de
     * la cle est recopie dans l'en-tete de chaque jeton : le verificateur sait
     * ainsi quelle cle publique employer, y compris pendant une rotation ou deux
     * cles coexistent.
     *
     * @param signingKey cle avec sa partie privee ({@link RsaKeys#signingKey})
     */
    public static JwtEncoder encoder(RSAKey signingKey) {
        if (!signingKey.isPrivate()) {
            throw new IllegalArgumentException("Signer un jeton exige la cle privee RSA.");
        }
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
    }

    /** En-tete de tout jeton RS256 d'identity-service : alg et typ ; le kid est ajoute a la signature. */
    public static JwsHeader header() {
        return JwsHeader.with(ALGORITHM).type("JWT").build();
    }

    /**
     * Ce qu'une SESSION doit respecter, une fois sa signature RS256 verifiee :
     * emetteur LabEco, expiration presente et non depassee (60 s de tolerance
     * d'horloge), audience {@value #SESSION_AUDIENCE}, sujet (le compte), et un
     * role de personne. Un jeton de service y echoue deux fois : par son
     * audience (un service) et par son role (service).
     */
    public static OAuth2TokenValidator<Jwt> sessionValidator() {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                // Le validateur d'horodatage de Spring laisse passer un jeton sans exp.
                new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
                new JwtAudienceValidator(SESSION_AUDIENCE),
                new JwtClaimValidator<String>(JwtClaimNames.SUB, subject -> subject != null && !subject.isBlank()),
                new JwtClaimValidator<Object>(ROLE_CLAIM, role -> role != null && SESSION_ROLES.contains(role)),
                adminMfaValidator());
    }

    /**
     * Une session d'ADMINISTRATEUR n'est valable que si elle prouve une
     * authentification multifacteur : « mfa » dans amr, et auth_time. Sinon
     * elle est refusee partout (401), sur toutes les routes de tous les
     * services, sans exception ni reglage pour la desactiver : un jeton
     * d'administrateur emis avant le MFA, ou par un code qui l'oublierait, ne
     * contourne rien. Les sessions des clients ne sont pas concernees, ni les
     * jetons de service (client_credentials), qui ne passent pas par ici.
     */
    public static OAuth2TokenValidator<Jwt> adminMfaValidator() {
        return jwt -> {
            if (!ADMIN_ROLE.equals(jwt.getClaimAsString(ROLE_CLAIM)) || provesMultiFactor(jwt)) {
                return OAuth2TokenValidatorResult.success();
            }
            // Tentative de contournement ou jeton d'avant le MFA : le sujet est un uuid, rien de secret.
            log.warn("Session d'administrateur sans preuve d'authentification multifacteur refusee (sujet {})",
                    jwt.getSubject());
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token",
                    "Session d'administration sans authentification multifacteur.", null));
        };
    }

    /** « mfa » dans amr, et une auth_time qui n'est pas dans le futur. */
    public static boolean provesMultiFactor(Jwt jwt) {
        List<String> methods = methods(jwt);
        if (!methods.contains(AMR_MULTI_FACTOR)) {
            return false;
        }
        Instant authTime = authTime(jwt);
        return authTime != null && !authTime.isAfter(Instant.now().plus(CLOCK_SKEW));
    }

    /** Methodes d'authentification (amr) ; vide si le claim manque ou n'est pas une liste. */
    public static List<String> methods(Jwt jwt) {
        Object amr = jwt.getClaim(AMR_CLAIM);
        if (!(amr instanceof Collection<?> values)) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).map(String::valueOf).toList();
    }

    private static Instant authTime(Jwt jwt) {
        Object value = jwt.getClaim(AUTH_TIME_CLAIM);
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof Number seconds) {
            return Instant.ofEpochSecond(seconds.longValue());
        }
        return null;
    }

    /**
     * Ce qu'un jeton de SERVICE doit respecter, sur une route reservee aux
     * services : emetteur, expiration, et une audience obligatoire qui nomme ce
     * service. Une session (audience {@value #SESSION_AUDIENCE}) y echoue ;
     * role, appelant et permission sont ensuite controles par
     * {@link ServiceAuthorization}.
     */
    public static OAuth2TokenValidator<Jwt> serviceValidator(String audience) {
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException("Le nom du service verificateur (audience) est obligatoire.");
        }
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(ISSUER),
                new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
                new JwtAudienceValidator(audience));
    }

    /** Permissions inscrites dans le claim scope ; vide s'il n'y en a pas. */
    public static Set<String> permissions(Jwt jwt) {
        Object scope = jwt.getClaim(SCOPE_CLAIM);
        Stream<String> values;
        if (scope instanceof String text) {
            values = Arrays.stream(text.trim().split("\\s+"));
        } else if (scope instanceof Collection<?> list) {
            // Forme tableau, emise par d'autres serveurs : acceptee a la lecture.
            values = list.stream().filter(Objects::nonNull).map(String::valueOf);
        } else {
            return Set.of();
        }
        return values.filter(value -> !value.isBlank()).collect(Collectors.toUnmodifiableSet());
    }

    // --- Roles ---------------------------------------------------------------

    /**
     * role « admin » -> ROLE_ADMIN : les services ecrivent hasRole("ADMIN").
     * Defense en profondeur : sans preuve MFA, un role admin ne donne AUCUNE
     * autorite, meme si un decodeur oubliait {@link #adminMfaValidator()}.
     */
    public static Converter<Jwt, Collection<GrantedAuthority>> roleAuthorities() {
        return jwt -> {
            String role = jwt.getClaimAsString(ROLE_CLAIM);
            if (role == null || role.isBlank() || (ADMIN_ROLE.equals(role) && !provesMultiFactor(jwt))) {
                return List.of();
            }
            return List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT)));
        };
    }

    public static JwtAuthenticationConverter authenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roleAuthorities());
        return converter;
    }
}
