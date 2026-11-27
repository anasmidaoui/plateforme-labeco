package ma.labeco.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class CallerTest {

    private static Jwt.Builder jwt(String role) {
        return Jwt.withTokenValue("jeton").header("alg", "RS256").subject("u").claim(JwtKeys.ROLE_CLAIM, role);
    }

    @Test
    void unClientEstRattacheASonLaboratoire() {
        // Nimbus rend les nombres JSON en Long ou en Integer selon leur taille.
        assertThat(Caller.from(jwt("client").claim(JwtKeys.ORG_CLAIM, 7).build()))
                .isEqualTo(new Caller(false, 7L));
        assertThat(Caller.from(jwt("client").claim(JwtKeys.ORG_CLAIM, 7L).build()))
                .isEqualTo(new Caller(false, 7L));
    }

    @Test
    void unAdministrateurVoitToutMemeSiUnLaboratoireTraine() {
        assertThat(Caller.from(jwt("admin").build())).isEqualTo(new Caller(true, null));
        assertThat(Caller.from(jwt("admin").claim(JwtKeys.ORG_CLAIM, 3L).build())).isEqualTo(new Caller(true, null));
    }

    @Test
    void unClientSansLaboratoireDoitSeReconnecter() {
        assertThatThrownBy(() -> Caller.from(jwt("client").build()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("reconnectez-vous");
    }
}
