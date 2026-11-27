package ma.labeco.pricing.api;

import static ma.labeco.common.security.ServiceNames.CATALOG;
import static ma.labeco.common.security.ServiceNames.PRICING;
import static ma.labeco.common.security.TokenFixtures.serviceClaims;
import static ma.labeco.common.security.TokenFixtures.sign;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.pricing.config.SecurityConfig;
import ma.labeco.pricing.infrastructure.PriceAdminRepository;
import ma.labeco.pricing.infrastructure.PriceRepository;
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
 * identity-service injoignable avant toute lecture du JWKS : aucune clé pour
 * vérifier le jeton, qui n'est donc pas accepté (503, et non 500 ni 200), sur
 * la route de service comme sur celles des personnes — et pas 401 : le front
 * ne déconnecte pas une personne dont la session est peut-être valide.
 */
@WebMvcTest({PricingController.class, AdminPricingController.class})
@Import(SecurityConfig.class)
class PricingServiceKeysUnavailableTest {

    @DynamicPropertySource
    static void unreachableJwks(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri",
                () -> "http://127.0.0.1:" + closedPort() + "/.well-known/jwks.json");
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PriceRepository prices;

    @MockitoBean
    private PriceAdminRepository adminPrices;

    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void sansCleVerifiableLaRouteRepond503EtNeLivreRien() throws Exception {
        mvc.perform(post("/api/pricing/prices")
                        .header(AUTHORIZATION, "Bearer " + sign(serviceClaims(CATALOG, PRICING, "pricing:read")))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"variantIds\":[11]}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_KEYS_UNAVAILABLE"));
        verify(prices, never()).currentPrices(anyList());
    }

    @Test
    void sansCleVerifiableUneSessionAdministrateurRecoit503SansEtreDeclareeInvalide() throws Exception {
        mvc.perform(put("/api/pricing/admin/prices/12")
                        .header(AUTHORIZATION, TokenFixtures.bearer(TokenFixtures.adminClaims()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amountHt\":95}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SESSION_KEYS_UNAVAILABLE"));
        verify(adminPrices, never()).replaceCurrentPrice(anyLong(), any());
    }
}
