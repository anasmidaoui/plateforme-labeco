package ma.labeco.identity.api;

import java.util.Map;
import ma.labeco.identity.config.IdentitySigningKey;
import ma.labeco.identity.config.ServiceTokenSecurityConfig;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Clés publiques de tous les jetons d'identity-service, sessions des personnes
 * et jetons de service (JWKS, RFC 7517), pour les services qui les vérifient.
 * Sans authentification : rien de secret n'y figure. Plusieurs
 * clés peuvent y être publiées pendant une rotation ; chaque jeton désigne la
 * sienne par son kid.
 *
 * <p>Non relayé par nginx : les services le lisent sur le réseau interne.
 */
@RestController
public class JwksController {

    private final IdentitySigningKey signingKey;

    public JwksController(IdentitySigningKey signingKey) {
        this.signingKey = signingKey;
    }

    @GetMapping(path = ServiceTokenSecurityConfig.JWKS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> jwks() {
        return signingKey.jwkSet();
    }
}
