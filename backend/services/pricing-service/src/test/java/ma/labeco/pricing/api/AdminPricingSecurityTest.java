package ma.labeco.pricing.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.pricing.config.SecurityConfig;
import ma.labeco.pricing.infrastructure.PriceAdminRepository;
import ma.labeco.pricing.infrastructure.PriceRepository;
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
 * Seule l'administration modifie les tarifs. Leur lecture en lot est réservée
 * à catalog-service et à son jeton de service (PricingServiceSecurityTest).
 */
@WebMvcTest({AdminPricingController.class, PricingController.class})
@Import(SecurityConfig.class)
class AdminPricingSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PriceAdminRepository prices;

    @MockitoBean
    private PriceRepository catalog;

    /** Session RS256 d'identity-service (clé de test). */
    private static String token(String role) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role));
    }

    @Test
    void lesTarifsNeSeLisentPlusSansJetonDeService() throws Exception {
        // Ni anonymement, ni avec une session (même d'administrateur) : catalog-service seul.
        mvc.perform(post("/api/pricing/prices").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"variantIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/pricing/prices").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[1]}"))
                .andExpect(status().isUnauthorized());
        verify(catalog, never()).currentPrices(org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void unClientNeModifiePasUnPrix() throws Exception {
        mvc.perform(put("/api/pricing/admin/prices/12").header("Authorization", token("client"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":95}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/pricing/admin/prices/12")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":95}"))
                .andExpect(status().isUnauthorized());
        verify(prices, never()).replaceCurrentPrice(anyLong(), any());
    }

    @Test
    void lAdministrationFixeUnPrixEtRecoitLeBaremeRecalcule() throws Exception {
        when(prices.currentPrice(12L)).thenReturn(Optional.of(new BigDecimal("100.00")));
        when(catalog.defaultTiers()).thenReturn(List.of(
                Map.of("min_qty", 1, "discount_pct", new BigDecimal("0.00")),
                Map.of("min_qty", 10, "discount_pct", new BigDecimal("9.00"))));

        mvc.perform(put("/api/pricing/admin/prices/12").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":200}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amountHt").value(200.0))
                .andExpect(jsonPath("$.tiers[1].unitPrice").value(182.0));
        verify(prices).replaceCurrentPrice(12L, new BigDecimal("200.00"));
    }

    @Test
    void unPrixNulEstRefuseAvecUnMessageLisible() throws Exception {
        mvc.perform(put("/api/pricing/admin/prices/12").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Le prix HT doit être supérieur à zéro."));
    }

    // --- Sessions refusées sur la saisie des tarifs ------------------------------------

    static List<TokenFixtures.Rejected> rejectedAdminSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedAdminSessions")
    void uneSessionAdministrateurInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(put("/api/pricing/admin/prices/12").header("Authorization", "Bearer " + session.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":95}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verify(prices, never()).replaceCurrentPrice(anyLong(), any());
    }
}
