package ma.labeco.cart.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.cart.application.CartOwner;
import ma.labeco.cart.application.CartService;
import ma.labeco.cart.config.SecurityConfig;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;
import ma.labeco.common.security.JwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Acces au panier avec de vrais jetons signes : la chaine Spring Security entiere est traversee. */
@WebMvcTest(CartController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + CartSecurityTest.SECRET)
class CartSecurityTest {

    static final String SECRET = "secret-de-test-cart-service-32-octets!";
    private static final String GUEST_ID = "3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b";
    private static final Cart ONE_LINE = new Cart(List.of(new CartLine("112-4193", 2)), Instant.EPOCH);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CartService carts;

    private static String token(String secret, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject("user-42")
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt)
                .claim(JwtKeys.ROLE_CLAIM, "client")
                .claim(JwtKeys.ORG_CLAIM, 1L)
                .build();
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return "Bearer " + JwtKeys.encoder(key).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static String client() {
        return token(SECRET, Instant.now().plus(Duration.ofHours(1)));
    }

    @Test
    void unVisiteurSansCompteUtiliseSonPanierInvite() throws Exception {
        when(carts.get(CartOwner.guest(GUEST_ID))).thenReturn(ONE_LINE);

        mvc.perform(get("/api/cart").header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].ref").value("112-4193"))
                .andExpect(jsonPath("$.itemCount").value(2));
    }

    @Test
    void connecteLePanierEstCeluiDuCompte() throws Exception {
        when(carts.add(eq(new CartOwner("user:user-42", false)), eq("112-4193"), eq(2))).thenReturn(ONE_LINE);

        mvc.perform(post("/api/cart/lines").header("Authorization", client())
                        .header(CartOwner.CART_ID_HEADER, GUEST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ref\":\"112-4193\",\"quantity\":2}"))
                .andExpect(status().isOk());
        verify(carts).add(new CartOwner("user:user-42", false), "112-4193", 2);
    }

    @Test
    void unIdentifiantDePanierForgeEstRefuse() throws Exception {
        mvc.perform(put("/api/cart/lines").header(CartOwner.CART_ID_HEADER, "user:user-42")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ref\":\"112-4193\",\"quantity\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CART_ID"));
    }

    @Test
    void laFusionExigeUnJeton() throws Exception {
        mvc.perform(post("/api/cart/merge").header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isUnauthorized());
        verify(carts, never()).mergeGuest(any(), any());

        when(carts.mergeGuest(any(), any())).thenReturn(ONE_LINE);
        mvc.perform(post("/api/cart/merge").header("Authorization", client())
                        .header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isOk());
        verify(carts).mergeGuest(new CartOwner("user:user-42", false), CartOwner.guest(GUEST_ID));
    }

    @Test
    void unJetonExpireNeRetombePasSilencieusementSurLePanierInvite() throws Exception {
        String expired = token(SECRET, Instant.now().minus(Duration.ofMinutes(1)));

        mvc.perform(get("/api/cart").header("Authorization", expired).header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isUnauthorized());
        verify(carts, never()).get(any());
    }
}
