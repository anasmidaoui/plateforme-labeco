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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import ma.labeco.cart.application.CartOwner;
import ma.labeco.cart.application.CartService;
import ma.labeco.cart.config.SecurityConfig;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Acces au panier avec de vrais jetons signes : la chaine Spring Security entiere est traversee. */
@WebMvcTest(CartController.class)
@Import(SecurityConfig.class)
class CartSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    private static final String GUEST_ID = "3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b";
    private static final Cart ONE_LINE = new Cart(List.of(new CartLine("112-4193", 2)), Instant.EPOCH);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CartService carts;

    /** Session RS256 d'un client (clé de test d'identity-service), pour le compte « user-42 ». */
    private static String token(Instant expiresAt) {
        return TokenFixtures.bearer(TokenFixtures.clientClaims(1L)
                .subject("user-42")
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt));
    }

    private static String client() {
        return token(Instant.now().plus(Duration.ofHours(1)));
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
        String expired = token(Instant.now().minus(Duration.ofMinutes(1)));

        mvc.perform(get("/api/cart").header("Authorization", expired).header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isUnauthorized());
        verify(carts, never()).get(any());
    }

    // --- Sessions refusées, jetons de service refusés ---------------------------------

    static List<TokenFixtures.Rejected> rejectedSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.clientClaims(1L).build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedSessions")
    void uneSessionInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(post("/api/cart/merge").header("Authorization", "Bearer " + session.token()).header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isUnauthorized());
        verify(carts, never()).mergeGuest(any(), any());
    }

    @Test
    void unJetonDeServiceNOuvreNiLaFusionNiLePanierDUnCompte() throws Exception {
        String service = TokenFixtures.bearer(TokenFixtures.serviceClaims(ServiceNames.ORDER, ServiceNames.INVENTORY,
                "inventory:reserve"));
        mvc.perform(post("/api/cart/merge").header("Authorization", service).header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/cart").header("Authorization", service).header(CartOwner.CART_ID_HEADER, GUEST_ID))
                .andExpect(status().isUnauthorized());
        verify(carts, never()).mergeGuest(any(), any());
        verify(carts, never()).get(any());
    }
}
