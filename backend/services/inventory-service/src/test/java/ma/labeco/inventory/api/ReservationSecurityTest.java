package ma.labeco.inventory.api;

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

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceTokens;
import ma.labeco.inventory.application.ReservationService;
import ma.labeco.inventory.config.SecurityConfig;
import ma.labeco.inventory.domain.InsufficientStock;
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

/** Seul order-service, avec son jeton de service, réserve ou libère du stock. */
@WebMvcTest(ReservationController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + ReservationSecurityTest.SECRET)
class ReservationSecurityTest {

    static final String SECRET = "secret-de-test-inventory-reservations";

    private static final String BASE = "/api/inventory/internal/orders/500/reservation";
    private static final String LINES = "{\"lines\":[{\"variantId\":11,\"quantity\":2}]}";
    private static final SecretKeySpec KEY =
            new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReservationService reservations;

    private static String session(String role) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject("u")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(Duration.ofHours(1)))
                .claim(JwtKeys.ROLE_CLAIM, role)
                .build();
        return "Bearer " + JwtKeys.encoder(KEY).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static String service() {
        return "Bearer " + new ServiceTokens(KEY, "order-service", Clock.systemUTC()).issue();
    }

    @Test
    void niUnClientNiUnAdministrateurNeReserventDirectement() throws Exception {
        mvc.perform(put(BASE).contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isUnauthorized());
        mvc.perform(put(BASE).header("Authorization", session("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(LINES))
                .andExpect(status().isForbidden());
        mvc.perform(delete(BASE).header("Authorization", session("admin")))
                .andExpect(status().isForbidden());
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
