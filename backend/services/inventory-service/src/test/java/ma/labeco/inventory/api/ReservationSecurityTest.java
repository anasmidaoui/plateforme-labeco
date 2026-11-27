package ma.labeco.inventory.api;

import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.TokenFixtures.serviceClaims;
import static ma.labeco.common.security.TokenFixtures.sign;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.inventory.application.ReservationService;
import ma.labeco.inventory.config.SecurityConfig;
import ma.labeco.inventory.domain.InsufficientStock;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Seul order-service, avec son jeton de service RS256 (inventory:reserve,
 * délivré par identity-service), réserve ou libère du stock.
 */
@WebMvcTest(ReservationController.class)
@Import(SecurityConfig.class)
class ReservationSecurityTest {

    private static final FakeIdentity IDENTITY = TokenFixtures.jwksServer();
    private static final String BASE = "/api/inventory/internal/orders/500/reservation";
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

    /** Session RS256 d'une personne (clé de test d'identity-service). */
    private static String session(String role) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role));
    }

    /** Le jeton qu'identity-service délivre à order-service. */
    private static String service() {
        return "Bearer " + sign(serviceClaims(ORDER, INVENTORY, "inventory:reserve"));
    }

    @Test
    void niUnClientNiUnAdministrateurNeReserventDirectement() throws Exception {
        mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isUnauthorized());
        // Une session, même signée RS256 par identity-service, n'est pas un jeton de service : sur cette route, elle est invalide (401).
        mvc.perform(put(BASE).header("Authorization", session("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(BASE).header("Authorization", session("admin")))
                .andExpect(status().isUnauthorized());
        verify(reservations, never()).reserve(anyLong(), anyList());
        verify(reservations, never()).release(anyLong());
    }

    @Test
    void orderServiceReserveAvecSonJeton() throws Exception {
        mvc.perform(put(BASE).header("Authorization", service())
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isNoContent());
        verify(reservations).reserve(eq(500L), anyList());
    }

    @Test
    void unStockInsuffisantRepond409AvecLeDetailChiffre() throws Exception {
        doThrow(new InsufficientStock(11, 1, 2)).when(reservations).reserve(eq(500L), anyList());

        mvc.perform(put(BASE).header("Authorization", service())
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.variantId").value(11))
                .andExpect(jsonPath("$.available").value(1))
                .andExpect(jsonPath("$.requested").value(2));
    }
}
