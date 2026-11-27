package ma.labeco.cart.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class CartOwnerTest {

    private static final Jwt JWT = Jwt.withTokenValue("t").header("alg", "RS256").subject("user-42").build();

    @Test
    void connecteLePanierDuCompteLEmporteSurLIdentifiantInvite() {
        assertThat(CartOwner.resolve(JWT, "3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b"))
                .isEqualTo(new CartOwner("user:user-42", false));
    }

    @Test
    void unInviteEstDesigneParUnUuid() {
        assertThat(CartOwner.resolve(null, "3F2B8C1E-9A4D-4E6F-8B7A-1C2D3E4F5A6B"))
                .isEqualTo(new CartOwner("guest:3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b", true));
        assertThat(CartOwner.resolve(null, null)).isNull();
        assertThat(CartOwner.resolve(null, " ")).isNull();
    }

    @Test
    void refuseToutIdentifiantQuiNEstPasUnUuid() {
        // Sans ce controle, « user:… » viserait le panier d'un compte.
        assertThatThrownBy(() -> CartOwner.guest("user:user-42")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CartOwner.guest("1-2-3-4-5")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CartOwner.guest("*")).isInstanceOf(BusinessException.class);
    }
}
