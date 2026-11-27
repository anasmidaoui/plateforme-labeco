package ma.labeco.inventory.api;

import static java.nio.charset.StandardCharsets.UTF_8;
import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.TokenFixtures.serviceClaims;
import static ma.labeco.common.security.TokenFixtures.sign;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.inventory.application.ReservationService;
import ma.labeco.inventory.config.SecurityConfig;
import ma.labeco.inventory.domain.InsufficientStock;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * /api/inventory/internal/** : réservation, libération et expédition du stock
 * d'une commande, réservées à order-service et à son jeton de service RS256
 * (audience inventory-service, permission inventory:reserve). Les clés
 * publiques sont lues par HTTP dans le JWKS d'un identity-service simulé.
 */
@WebMvcTest(ReservationController.class)
@Import(SecurityConfig.class)
class InternalRoutesSecurityTest {

    private static final FakeIdentity IDENTITY = TokenFixtures.jwksServer();
    private static final String LINES = "{\"lines\":[{\"variantId\":11,\"quantity\":2}]}";

    @DynamicPropertySource
    static void identityJwks(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", () -> IDENTITY.url() + TokenFixtures.JWKS_PATH);
    }

    @AfterAll
    static void stopIdentity() {
        IDENTITY.close();
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReservationService reservations;

    /** Les trois opérations d'order-service sur le stock d'une commande, contrats inchangés. */
    enum Operation {
        RESERVE(HttpMethod.PUT, "/api/inventory/internal/orders/500/reservation", true),
        RELEASE(HttpMethod.DELETE, "/api/inventory/internal/orders/500/reservation", false),
        SHIP(HttpMethod.POST, "/api/inventory/internal/orders/500/shipment", true);

        private final HttpMethod method;
        private final String path;
        private final boolean withLines;

        Operation(HttpMethod method, String path, boolean withLines) {
            this.method = method;
            this.path = path;
            this.withLines = withLines;
        }

        MockHttpServletRequestBuilder request(String token) {
            MockHttpServletRequestBuilder request = MockMvcRequestBuilders.request(method, path);
            if (withLines) {
                request.contentType(MediaType.APPLICATION_JSON).content(LINES);
            }
            if (token != null) {
                request.header(AUTHORIZATION, "Bearer " + token);
            }
            return request;
        }
    }

    private ResultActions perform(Operation operation, String token) throws Exception {
        return mvc.perform(operation.request(token));
    }

    private void unauthorized(Operation operation, String token) throws Exception {
        perform(operation, token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_TOKEN_REQUIRED"));
    }

    private void forbidden(Operation operation, String token) throws Exception {
        perform(operation, token)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_FORBIDDEN"));
    }

    private void verifyStockUntouched() {
        verify(reservations, never()).reserve(anyLong(), anyList());
        verify(reservations, never()).release(anyLong());
        verify(reservations, never()).ship(anyLong(), anyList());
    }

    /** Le jeton qu'identity-service délivre à order-service. */
    private static String order() {
        return sign(serviceClaims(ORDER, INVENTORY, "inventory:reserve"));
    }

    /** Un jeton d'order dont le contenu a été retouché (permission élargie), signature d'origine gardée. */
    private static String tampered() {
        String[] parts = order().split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), UTF_8)
                .replace("inventory:reserve", "inventory:admin inventory:reserve");
        return parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(UTF_8))
                + "." + parts[2];
    }

    /** Session RS256 d'une personne, signée par la même clé que les jetons de service. */
    private static String session(String role) {
        return sign(TokenFixtures.sessionClaims(role));
    }

    // --- Accès autorisé : réponse métier normale ------------------------------------

    @ParameterizedTest
    @EnumSource(Operation.class)
    void orderServiceAvecInventoryReserveRealiseLOperation(Operation operation) throws Exception {
        perform(operation, order()).andExpect(status().isNoContent());

        switch (operation) {
            case RESERVE -> verify(reservations).reserve(eq(500L), anyList());
            case RELEASE -> verify(reservations).release(500L);
            case SHIP -> verify(reservations).ship(eq(500L), anyList());
        }
    }

    @Test
    void unStockInsuffisantALExpeditionGardeSonContrat409() throws Exception {
        doThrow(new InsufficientStock(11, 1, 2)).when(reservations).ship(eq(500L), anyList());

        perform(Operation.SHIP, order())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.variantId").value(11))
                .andExpect(jsonPath("$.available").value(1))
                .andExpect(jsonPath("$.requested").value(2));
    }

    // --- 401 : jeton absent ou invalide --------------------------------------------------

    @ParameterizedTest
    @EnumSource(Operation.class)
    void sansJetonOuAvecUnJetonInvalideLeStockNeBougePas(Operation operation) throws Exception {
        Instant past = Instant.now().minus(Duration.ofMinutes(10));
        unauthorized(operation, null);
        unauthorized(operation, "pas-un-jeton");
        // HS256, même avec toutes les claims d'order : refusé (ancien mécanisme, secret partagé).
        unauthorized(operation, TokenFixtures.signHs256(TokenFixtures.OLD_HS256_DEV_SECRET,
                serviceClaims(ORDER, INVENTORY, "inventory:reserve")));
        unauthorized(operation, sign(TokenFixtures.generate(), serviceClaims(ORDER, INVENTORY, "inventory:reserve")));
        unauthorized(operation, tampered());
        unauthorized(operation, sign(serviceClaims(ORDER, INVENTORY, "inventory:reserve")
                .issuedAt(past).expiresAt(past.plusSeconds(300))));
        unauthorized(operation, sign(serviceClaims(ORDER, INVENTORY, "inventory:reserve")
                .issuer("https://pirate.example")));
        unauthorized(operation, sign(serviceClaims(ORDER, PRICING, "inventory:reserve")));
        unauthorized(operation, sign(serviceClaims(ORDER, null, "inventory:reserve")));
        unauthorized(operation, session("admin"));
        verifyStockUntouched();
    }

    // --- 403 : jeton valide, appel non autorisé par la matrice ---------------------------

    @ParameterizedTest
    @EnumSource(Operation.class)
    void unJetonValideNonAutoriseNeTouchePasAuStock(Operation operation) throws Exception {
        forbidden(operation, sign(serviceClaims(ORDER, INVENTORY, "inventory:reserve")
                .claim(JwtKeys.ROLE_CLAIM, "client")));
        forbidden(operation, sign(serviceClaims(ORDER, INVENTORY, null)));
        forbidden(operation, sign(serviceClaims(ORDER, INVENTORY, "inventory:read")));
        // catalog-service : ni l'appelant ni la permission de la matrice, même s'il prétend l'avoir.
        forbidden(operation, sign(serviceClaims(CATALOG, INVENTORY, "inventory:read")));
        forbidden(operation, sign(serviceClaims(CATALOG, INVENTORY, "inventory:reserve")));
        forbidden(operation, sign(serviceClaims("unknown-service", INVENTORY, "inventory:reserve")));
        verifyStockUntouched();
    }

    @Test
    void toutCheminSousInternalEstProtegeDOffice() throws Exception {
        mvc.perform(MockMvcRequestBuilders.put("/api/inventory/internal/orders/500/reservation/")
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.get("/api/inventory/internal/un-futur-endpoint"))
                .andExpect(status().isUnauthorized());
        verifyStockUntouched();
    }
}
