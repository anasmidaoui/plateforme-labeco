package ma.labeco.identity.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Clé RSA d'identity-service, qui signe tous ses jetons (RS256) : sessions des
 * personnes et jetons de service. Variables JWT_RSA_PRIVATE_KEY_PATH et
 * JWT_RSA_PREVIOUS_PUBLIC_KEY_PATHS.
 *
 * @param privateKeyPath         fichier PEM PKCS#8 de la clé privée RSA ; vide, une clé
 *                               temporaire est générée (développement et test seulement)
 * @param previousPublicKeyPaths clés publiques précédentes, encore publiées dans le JWKS
 *                               pendant une rotation : au moins le temps que les jetons
 *                               qu'elles ont signés expirent, soit la plus longue session
 *                               (labeco.jwt.ttl, 8 h par défaut)
 */
@ConfigurationProperties("labeco.jwt.rsa")
public record SigningKeyProperties(String privateKeyPath, List<String> previousPublicKeyPaths) {

    public SigningKeyProperties {
        privateKeyPath = privateKeyPath == null ? "" : privateKeyPath.trim();
        previousPublicKeyPaths = previousPublicKeyPaths == null ? List.of()
                : previousPublicKeyPaths.stream().filter(path -> path != null && !path.isBlank()).map(String::trim)
                        .toList();
    }
}
