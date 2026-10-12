package ma.labeco.pricing.api;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.pricing.config.SecurityConfig;
import ma.labeco.pricing.infrastructure.PriceAdminRepository;
import ma.labeco.pricing.infrastructure.PriceRepository;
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

/** Les tarifs se lisent sans jeton ; seule l'administration les modifie. */
@WebMvcTest({AdminPricingController.class, PricingController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + AdminPricingSecurityTest.SECRET)
class AdminPricingSecurityTest {

    static final String SECRET = "secret-de-test-pricing-service-32-oct";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PriceAdminRepository prices;

    @MockitoBean
    private PriceRepository catalog;

    private static String token(String role) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject("u")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(Duration.ofHours(1)))
                .claim(JwtKeys.ROLE_CLAIM, role)
                .build();
        var key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return "Bearer " + JwtKeys.encoder(key).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    @Test
    void lesTarifsRestentLisiblesSansJeton() throws Exception {
        mvc.perform(post("/api/pricing/prices").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"variantIds\":[1]}"))
                .andExpect(status().isOk());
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
}
