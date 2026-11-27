package ma.labeco.inventory.api;

import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.TokenFixtures.serviceClaims;
import static ma.labeco.common.security.TokenFixtures.sign;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.inventory.application.ReservationService;
import ma.labeco.inventory.config.SecurityConfig;
import ma.labeco.inventory.infrastructure.StockAdminRepository;
import ma.labeco.inventory.infrastructure.StockHistoryRepository;
import ma.labeco.inventory.infrastructure.StockRepository;
import ma.labeco.inventory.infrastructure.SupplyRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * POST /api/inventory/availability et /availability/warehouses : catalog-service
 * seul, avec un jeton de service RS256 adressé à inventory-service et portant
 * inventory:read. Les réservations restent à order-service (InternalRoutesSecurityTest).
 */
@WebMvcTest({AvailabilityController.class, ReservationController.class, AdminStockController.class})
@Import(SecurityConfig.class)
class InventoryServiceSecurityTest {

    private static final FakeIdentity IDENTITY = TokenFixtures.jwksServer();
    private static final String BODY = "{\"variantIds\":[11]}";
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
    private StockRepository stock;

    @MockitoBean
    private SupplyRepository supply;

    @MockitoBean
    private ReservationService reservations;

    @MockitoBean
    private StockAdminRepository stockAdmin;

    @MockitoBean
    private StockHistoryRepository history;

    @BeforeEach
    void stock() {
        when(supply.averageDelays(anyCollection())).thenReturn(Map.of());
        when(stock.availability(anyList())).thenReturn(List.of(Map.of(
                "variant_id", 11L, "qty_available", 7, "threshold", 2, "has_eta", false, "lead_time", "48h")));
        when(stock.byWarehouse(anyList())).thenReturn(List.of(Map.of(
                "variant_id", 11L, "code", "CASA", "name", "Casablanca", "city", "Casablanca",
                "qty_available", 7, "lead_time", "48h")));
    }

    private ResultActions read(String path, String token) throws Exception {
        MockHttpServletRequestBuilder request = post(path).contentType(MediaType.APPLICATION_JSON).content(BODY);
        if (token != null) {
            request.header(AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private void unauthorized(String path, String token) throws Exception {
        read(path, token).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_TOKEN_REQUIRED"));
        verifyNothingRead();
    }

    private void forbidden(String path, String token) throws Exception {
        read(path, token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_FORBIDDEN"));
        verifyNothingRead();
    }

    private void verifyNothingRead() {
        verify(stock, never()).availability(anyList());
        verify(stock, never()).byWarehouse(anyList());
    }

    /** Session RS256 d'une personne, signée par la même clé que les jetons de service. */
    private static String session(String role) {
        return sign(TokenFixtures.sessionClaims(role));
    }

    /**
     * L'ancien jeton d'order-service, qu'il signait lui-même en HS256 avec le
     * secret partagé (role « service ») : refusé partout désormais.
     */
    private static String legacyOrderToken() {
        Instant now = Instant.now();
        return TokenFixtures.signHs256(TokenFixtures.OLD_HS256_DEV_SECRET, JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER).subject(ORDER)
                .issuedAt(now).expiresAt(now.plusSeconds(60))
                .claim(JwtKeys.ROLE_CLAIM, JwtKeys.SERVICE_ROLE));
    }

    // --- Accès autorisé : contrat HTTP inchangé ------------------------------------

    @Test
    void catalogAvecInventoryReadLitLaDisponibiliteCommeAvant() throws Exception {
        read("/api/inventory/availability", sign(serviceClaims(CATALOG, INVENTORY, "inventory:read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['11'].stockStatus").isNotEmpty())
                .andExpect(jsonPath("$['11'].qtyAvailable").value(7));
    }

    @Test
    void catalogAvecInventoryReadLitLeDetailParDepotCommeAvant() throws Exception {
        read("/api/inventory/availability/warehouses", sign(serviceClaims(CATALOG, INVENTORY, "inventory:read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['11'][0].code").value("CASA"));
    }

    // --- 401 : jeton absent ou invalide, sur les deux routes ---------------------------

    @ParameterizedTest
    @ValueSource(strings = {"/api/inventory/availability", "/api/inventory/availability/warehouses"})
    void sansJetonOuAvecUnJetonInvalideLesRoutesSontFermees(String path) throws Exception {
        Instant past = Instant.now().minus(Duration.ofMinutes(10));
        unauthorized(path, null);
        unauthorized(path, TokenFixtures.signHs256(TokenFixtures.OLD_HS256_DEV_SECRET,
                serviceClaims(CATALOG, INVENTORY, "inventory:read")));
        unauthorized(path, session("admin"));
        unauthorized(path, sign(serviceClaims(CATALOG, INVENTORY, "inventory:read")
                .issuedAt(past).expiresAt(past.plusSeconds(300))));
        unauthorized(path, sign(serviceClaims(CATALOG, INVENTORY, "inventory:read").issuer("https://pirate.example")));
        unauthorized(path, sign(serviceClaims(CATALOG, PRICING, "inventory:read")));
        unauthorized(path, sign(serviceClaims(CATALOG, null, "inventory:read")));
        unauthorized(path, sign(TokenFixtures.generate(), serviceClaims(CATALOG, INVENTORY, "inventory:read")));
        // L'ancien jeton HS256 d'order-service n'ouvre rien.
        unauthorized(path, legacyOrderToken());
    }

    // --- 403 : jeton valide, appel non autorisé par la matrice, sur les deux routes ---------

    @ParameterizedTest
    @ValueSource(strings = {"/api/inventory/availability", "/api/inventory/availability/warehouses"})
    void unJetonValideNonAutoriseParLaMatriceEstInterdit(String path) throws Exception {
        forbidden(path, sign(serviceClaims(CATALOG, INVENTORY, "inventory:read").claim(JwtKeys.ROLE_CLAIM, "client")));
        forbidden(path, sign(serviceClaims(CATALOG, INVENTORY, null)));
        forbidden(path, sign(serviceClaims(CATALOG, INVENTORY, "pricing:read")));
        // inventory:reserve est la permission d'order-service, pas une lecture.
        forbidden(path, sign(serviceClaims(CATALOG, INVENTORY, "inventory:reserve")));
        forbidden(path, sign(serviceClaims(ORDER, INVENTORY, "inventory:read")));
        forbidden(path, sign(serviceClaims("unknown-service", INVENTORY, "inventory:read")));
    }

    @Test
    void uneVarianteDuCheminNeContournePasLaProtection() throws Exception {
        mvc.perform(post("/api/inventory/availability/").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/inventory/availability/warehouses/").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isNotFound());
        verifyNothingRead();
    }

    // --- Non-régression : réservations d'order-service et saisie de l'administration -------------

    @Test
    void lesReservationsDOrderServicePassentParSonJetonRs256EtPlusParLAncienJetonHs256() throws Exception {
        String base = "/api/inventory/internal/orders/500";
        String order = sign(serviceClaims(ORDER, INVENTORY, "inventory:reserve"));
        mvc.perform(put(base + "/reservation").header(AUTHORIZATION, "Bearer " + order)
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isNoContent());
        mvc.perform(post(base + "/shipment").header(AUTHORIZATION, "Bearer " + order)
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isNoContent());
        verify(reservations).reserve(eq(500L), anyList());
        verify(reservations).ship(eq(500L), anyList());

        mvc.perform(put(base + "/reservation").header(AUTHORIZATION, "Bearer " + legacyOrderToken())
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void leJetonDuCatalogueNOuvreNiLesReservationsNiLaSaisie() throws Exception {
        String catalog = sign(serviceClaims(CATALOG, INVENTORY, "inventory:read"));
        // Jeton valide, mais ni le bon appelant ni la bonne permission : interdit.
        mvc.perform(put("/api/inventory/internal/orders/500/reservation").header(AUTHORIZATION, "Bearer " + catalog)
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/inventory/admin/stock/12").header(AUTHORIZATION, "Bearer " + catalog)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouses\":[{\"code\":\"CASA\",\"qtyOnHand\":40,\"leadTime\":\"48h\"}]}"))
                .andExpect(status().isUnauthorized());
        verify(reservations, never()).reserve(anyLong(), anyList());
    }
}
