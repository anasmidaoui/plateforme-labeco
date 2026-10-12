package ma.labeco.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import javax.crypto.SecretKey;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

/**
 * Format des jetons LabEco, en un seul endroit : l'emetteur et les services qui
 * verifient ne peuvent pas diverger. Sans etat Spring, pour que les tests
 * signent et verifient exactement comme en production.
 */
public final class JwtKeys {

    /** Emetteur inscrit dans chaque jeton, et exige a la verification. */
    public static final String ISSUER = "labeco-identity";

    /** « admin » ou « client ». */
    public static final String ROLE_CLAIM = "role";
    /** Laboratoire du client (organization.id d'identity-service) ; absent pour un admin. */
    public static final String ORG_CLAIM = "org";
    public static final String EMAIL_CLAIM = "email";

    private JwtKeys() {
    }

    public static JwtEncoder encoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    public static JwtDecoder decoder(SecretKey key) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        // Expiration ET emetteur : un jeton signe ailleurs avec la meme cle ne passe pas.
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    /** role « admin » -> ROLE_ADMIN : les services ecrivent hasRole("ADMIN"). */
    public static Converter<Jwt, Collection<GrantedAuthority>> roleAuthorities() {
        return jwt -> {
            String role = jwt.getClaimAsString(ROLE_CLAIM);
            return role == null || role.isBlank()
                    ? List.of()
                    : List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT)));
        };
    }

    public static JwtAuthenticationConverter authenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roleAuthorities());
        return converter;
    }
}
