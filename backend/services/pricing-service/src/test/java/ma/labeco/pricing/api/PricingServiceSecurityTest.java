package ma.labeco.pricing.api;

import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.INVENTORY;
import static ma.labeco.common.security.ServiceNames.ORDER;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.TokenFixtures.serviceClaims;
import static ma.labeco.common.security.TokenFixtures.sign;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.common.security.FakeIdentity;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.pricing.config.SecurityConfig;
import ma.labeco.pricing.infrastructure.PriceAdminRepository;
import ma.labeco.pricing.infrastructure.PriceRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * POST /api/pricing/prices : catalog-service seul, avec un jeton de service
 * RS256 adressé à pricing-service et portant pricing:read. Les clés publiques
 * sont lues par HTTP dans le JWKS d'un identity-service simulé.
 */
@WebMvcTest({PricingController.class, AdminPricingController.class})
@Import(SecurityConfig.class)
class PricingServiceSecurityTest {

    private static final FakeIdentity IDENTITY = TokenFixtures.jwksServer();
    private static final String BODY = "{\"variantIds\":[11]}";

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
    private PriceRepository prices;

    @MockitoBean
    private PriceAdminRepository adminPrices;

    @BeforeEach
    void tarifs() {
        when(prices.defaultTiers()).thenReturn(List.of(Map.of("min_qty", 1, "discount_pct", new BigDecimal("0.00"))));
        when(prices.currentPrices(anyList()))
                .thenReturn(List.of(Map.of("variant_id", 11L, "amount_ht", new BigDecimal("42.00"))));
    }

    private ResultActions requestPrices(String token) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/pricing/prices")
                .contentType(MediaType.APPLICATION_JSON)
                .content(BODY);
        if (token != null) {
            request.header(AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    /** Session RS256 d'une personne, signée par la même clé que les jetons de service. */
    private static String session(String role) {
        return sign(TokenFixtures.sessionClaims(role));
    }

    private void unauthorized(String token) throws Exception {
        requestPrices(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SERVICE_TOKEN_REQUIRED"));
        verify(prices, never()).currentPrices(anyList());
    }

    private void forbidden(String token) throws Exception {
        requestPrices(token)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SERVICE_FORBIDDEN"));
        verify(prices, never()).currentPrices(anyList());
    }

    // --- Accès autorisé : contrat HTTP inchangé ------------------------------------

    @Test
    void catalogAvecPricingReadObtientLesTarifsCommeAvant() throws Exception {
        requestPrices(sign(serviceClaims(CATALOG, PRICING, "pricing:read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['11'].amountHt").value(42.0))
                .andExpect(jsonPath("$['11'].tiers[0].minQty").value(1));
        verify(prices).currentPrices(List.of(11L));
    }

    // --- 401 : jeton absent ou invalide ---------------------------------------------

    @Test
    void sansJetonLaRouteEstFermee() throws Exception {
        unauthorized(null);
    }

    @Test
    void unJetonHs256EstRefuseMemeAvecLesClaimsDUnService() throws Exception {
        unauthorized(TokenFixtures.signHs256(TokenFixtures.OLD_HS256_DEV_SECRET, serviceClaims(CATALOG, PRICING, "pricing:read")));
    }

    @Test
    void uneSessionMemeAdministrateurNOuvrePasLaRouteDeService() throws Exception {
        // Signée RS256 par identity-service comme un jeton de service : refusée par son audience.
        unauthorized(session("admin"));
        unauthorized(session("client"));
    }

    @Test
    void unJetonExpireEstRefuse() throws Exception {
        Instant past = Instant.now().minus(Duration.ofMinutes(10));
        unauthorized(sign(serviceClaims(CATALOG, PRICING, "pricing:read").issuedAt(past).expiresAt(past.plusSeconds(300))));
    }

    @Test
    void unEmetteurInconnuEstRefuse() throws Exception {
        unauthorized(sign(serviceClaims(CATALOG, PRICING, "pricing:read").issuer("https://pirate.example")));
    }

    @Test
    void unJetonAdresseAUnAutreServiceOuSansAudienceEstRefuse() throws Exception {
        unauthorized(sign(serviceClaims(CATALOG, INVENTORY, "pricing:read")));
        unauthorized(sign(serviceClaims(CATALOG, null, "pricing:read")));
    }

    @Test
    void unJetonSigneParUneCleNonPublieeEstRefuse() throws Exception {
        unauthorized(sign(TokenFixtures.generate(), serviceClaims(CATALOG, PRICING, "pricing:read")));
    }

    // --- 403 : jeton valide, appel non autorisé par la matrice -----------------------

    @Test
    void unJetonSansRoleServiceEstInterdit() throws Exception {
        forbidden(sign(serviceClaims(CATALOG, PRICING, "pricing:read").claim(JwtKeys.ROLE_CLAIM, "client")));
    }

    @Test
    void unJetonSansPermissionEstInterdit() throws Exception {
        forbidden(sign(serviceClaims(CATALOG, PRICING, null)));
    }

    @Test
    void uneAutrePermissionNOuvrePasLesTarifs() throws Exception {
        forbidden(sign(serviceClaims(CATALOG, PRICING, "inventory:read")));
    }

    @Test
    void unServiceQueLaMatriceNAutorisePasEstInterdit() throws Exception {
        forbidden(sign(serviceClaims(ORDER, PRICING, "pricing:read")));
        forbidden(sign(serviceClaims("unknown-service", PRICING, "pricing:read")));
    }

    // --- Pas de contournement, routes existantes inchangées -----------------------------

    @Test
    void niUneVarianteDuCheminNiUneAutreMethodeNeContournentLaProtection() throws Exception {
        mvc.perform(post("/api/pricing/prices/").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/pricing/prices")).andExpect(status().isUnauthorized());
        verify(prices, never()).currentPrices(anyList());
    }

    @Test
    void unJetonDeServiceNOuvrePasLaSaisieQuiResteAuxAdministrateurs() throws Exception {
        String catalog = sign(serviceClaims(CATALOG, PRICING, "pricing:read"));
        mvc.perform(put("/api/pricing/admin/prices/12").header(AUTHORIZATION, "Bearer " + catalog)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":95}"))
                .andExpect(status().isUnauthorized());
        verify(adminPrices, never()).replaceCurrentPrice(anyLong(), any());

        when(adminPrices.currentPrice(12L)).thenReturn(Optional.of(new BigDecimal("100.00")));
        mvc.perform(put("/api/pricing/admin/prices/12").header(AUTHORIZATION, "Bearer " + session("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":95}"))
                .andExpect(status().isOk());
    }
}
