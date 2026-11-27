package ma.labeco.inventory.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.inventory.config.SecurityConfig;
import ma.labeco.inventory.infrastructure.StockAdminRepository.WarehouseStock;
import ma.labeco.inventory.infrastructure.StockAdminRepository;
import ma.labeco.inventory.infrastructure.StockRepository;
import ma.labeco.inventory.infrastructure.SupplyRepository;
import org.junit.jupiter.api.AfterAll;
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

/**
 * Seule l'administration saisit le stock. La disponibilite en lot est reservee
 * a catalog-service et a son jeton de service (InventoryServiceSecurityTest).
 */
@WebMvcTest({AdminStockController.class, AvailabilityController.class})
@Import(SecurityConfig.class)
class AdminStockSecurityTest {

    /** JWKS d'un identity-service simulé, pour les lectures faites avec un jeton de service. */
    private static final FakeIdentity IDENTITY = TokenFixtures.jwksServer();

    @DynamicPropertySource
    static void identityJwks(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", () -> IDENTITY.url() + TokenFixtures.JWKS_PATH);
    }

    @AfterAll
    static void stopIdentity() {
        IDENTITY.close();
    }

    private static final String BODY = "{\"warehouses\":[{\"code\":\"CASA\",\"qtyOnHand\":40,\"leadTime\":\"48h\"}]}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private StockAdminRepository stock;

    @MockitoBean
    private StockRepository availability;

    @MockitoBean
    private SupplyRepository supply;

    @MockitoBean
    private ma.labeco.inventory.infrastructure.StockHistoryRepository history;

    /** Session RS256 d'identity-service (clé de test). */
    private static String token(String role) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role));
    }

    @Test
    void laDisponibiliteNeSeLitPlusSansJetonDeService() throws Exception {
        // Ni anonymement, ni avec une session (même d'administrateur) : catalog-service seul.
        mvc.perform(post("/api/inventory/availability").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"variantIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/inventory/availability").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        org.mockito.Mockito.verify(availability, org.mockito.Mockito.never())
                .availability(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void unClientNeSaisitPasLeStock() throws Exception {
        mvc.perform(put("/api/inventory/admin/stock/12").header("Authorization", token("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verify(stock, never()).upsert(anyLong(), anyString(), anyInt(), anyInt(), any(), any());
    }

    @Test
    void lAdministrationSaisitLeStockEtVoitLaPastilleResultante() throws Exception {
        when(stock.lockReserved(12L, "CASA")).thenReturn(Optional.of(2));
        when(stock.stock(12L)).thenReturn(List.of(
                new WarehouseStock("CASA", "Depot central", "Casablanca", 40, 2, 5, "48h", null),
                new WarehouseStock("TNG", "Depot Tanger", "Tanger", 0, 0, 5, "48h", null)));

        mvc.perform(put("/api/inventory/admin/stock/12").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockStatus").value("in-stock"))
                .andExpect(jsonPath("$.qtyAvailable").value(38));
        verify(stock).upsert(12L, "CASA", 40, 5, "48h", null);
    }

    @Test
    void leStockNePeutPasDescendreSousLesReservations() throws Exception {
        when(stock.lockReserved(12L, "CASA")).thenReturn(Optional.of(50));

        mvc.perform(put("/api/inventory/admin/stock/12").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BELOW_RESERVED"));
        verify(stock, never()).upsert(anyLong(), anyString(), anyInt(), anyInt(), any(), any());
    }

    @Test
    void unDelaiMoyenSeRegleSurTousLesConditionnementsDUnProduit() throws Exception {
        mvc.perform(put("/api/inventory/admin/supply").header("Authorization", token("client"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[12,13],\"averageDelayDays\":5}"))
                .andExpect(status().isForbidden());
        verify(supply, never()).set(any(), any());

        mvc.perform(put("/api/inventory/admin/supply").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[12,13,12],\"averageDelayDays\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageDelayDays").value(5));
        verify(supply).set(List.of(12L, 13L), 5);

        mvc.perform(put("/api/inventory/admin/supply").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[12],\"averageDelayDays\":null}"))
                .andExpect(status().isOk());
        verify(supply).set(List.of(12L), null);
    }

    @Test
    void unDelaiMoyenHorsBornesEstRefuse() throws Exception {
        mvc.perform(put("/api/inventory/admin/supply").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[12],\"averageDelayDays\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le délai moyen doit être compris entre 1 et 365 jours."));
        verify(supply, never()).set(any(), any());
    }

    @Test
    void sansStockLeDelaiMoyenRemplaceLaRupture() throws Exception {
        when(supply.averageDelays(any())).thenReturn(Map.of(12L, 5));
        when(stock.stock(12L)).thenReturn(List.of(
                new WarehouseStock("CASA", "Depot central", "Casablanca", 0, 0, 5, "48h", null)));
        when(supply.averageDelay(12L)).thenReturn(Optional.of(5));

        // Référence sans aucune ligne de stock : elle se commande quand même.
        // Lue comme le fait catalog-service, avec son jeton de service.
        String catalog = TokenFixtures.sign(TokenFixtures.serviceClaims(
                ServiceNames.CATALOG, ServiceNames.INVENTORY, "inventory:read"));
        mvc.perform(post("/api/inventory/availability").header("Authorization", "Bearer " + catalog)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"variantIds\":[12]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['12'].stockStatus").value("average-delay"))
                .andExpect(jsonPath("$['12'].leadTime").value("5 j"));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/inventory/admin/stock/12").header("Authorization", token("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockStatus").value("average-delay"))
                .andExpect(jsonPath("$.averageDelayDays").value(5));
    }

    @Test
    void uneSaisieEstInscriteALHistoriqueChampParChamp() throws Exception {
        when(stock.lockReserved(12L, "CASA")).thenReturn(Optional.of(2));
        // Avant la saisie : 10 en stock ; après : 40.
        when(stock.stock(12L)).thenReturn(
                List.of(new WarehouseStock("CASA", "Depot central", "Casablanca", 10, 2, 5, "48h", null)),
                List.of(new WarehouseStock("CASA", "Depot central", "Casablanca", 40, 2, 5, "48h", null)));

        mvc.perform(put("/api/inventory/admin/stock/12").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());

        verify(history).record(eq(12L), eq("CASA"), eq("adjustment"), any(), eq(List.of(
                new ma.labeco.inventory.infrastructure.StockHistoryRepository.FieldChange("En stock", "10", "40"))));
    }

    @Test
    void unEntrepotInconnuEstRefuse() throws Exception {
        when(stock.lockReserved(12L, "XYZ")).thenReturn(Optional.empty());

        mvc.perform(put("/api/inventory/admin/stock/12").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouses\":[{\"code\":\"XYZ\",\"qtyOnHand\":1}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_WAREHOUSE"));
    }

    // --- Sessions refusées sur la saisie du stock -----------------------------------

    static List<TokenFixtures.Rejected> rejectedAdminSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedAdminSessions")
    void uneSessionAdministrateurInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(put("/api/inventory/admin/stock/12").header("Authorization", "Bearer " + session.token())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verify(stock, never()).upsert(anyLong(), anyString(), anyInt(), anyInt(), any(), any());
    }
}
