package ma.labeco.order.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.Caller;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.order.application.OrderService;
import ma.labeco.order.config.SecurityConfig;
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

/**
 * Regles d'acces de l'API commandes, avec de vrais jetons signes : la chaine
 * Spring Security entiere est traversee (signature, emetteur, expiration, roles).
 */
@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + OrderSecurityTest.SECRET)
class OrderSecurityTest {

    static final String SECRET = "secret-de-test-order-service-32-octets";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private OrderService orders;

    private static String token(String secret, String role, Long org, Instant expiresAt) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(UUID.randomUUID().toString())
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt)
                .claim(JwtKeys.ROLE_CLAIM, role);
        if (org != null) {
            claims.claim(JwtKeys.ORG_CLAIM, org);
        }
        var key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return "Bearer " + JwtKeys.encoder(key).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
    }

    private static String client(long org) {
        return token(SECRET, "client", org, Instant.now().plus(Duration.ofHours(1)));
    }

    private static String admin() {
        return token(SECRET, "admin", null, Instant.now().plus(Duration.ofHours(1)));
    }

    @Test
    void sansJetonLaListeEstRefuseeAvecUnMessageLisible() throws Exception {
        mvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Connectez-vous pour accéder à vos commandes."));
        verify(orders, never()).list(any());
    }

    @Test
    void unJetonForgeOuExpireEstRefuse() throws Exception {
        String forged = token("une-autre-cle-de-trente-deux-octets-xx", "admin", null,
                Instant.now().plus(Duration.ofHours(1)));
        String expired = token(SECRET, "client", 1L, Instant.now().minus(Duration.ofMinutes(1)));

        mvc.perform(get("/api/orders").header("Authorization", forged)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders").header("Authorization", expired)).andExpect(status().isUnauthorized());
        verify(orders, never()).list(any());
    }

    @Test
    void unClientListeLesCommandesDeSonLaboratoire() throws Exception {
        when(orders.list(new Caller(false, 7L))).thenReturn(List.of());

        mvc.perform(get("/api/orders").header("Authorization", client(7L))).andExpect(status().isOk());
        verify(orders).list(new Caller(false, 7L));
    }

    @Test
    void lAdministrationListeTout() throws Exception {
        mvc.perform(get("/api/orders").header("Authorization", admin())).andExpect(status().isOk());
        verify(orders).list(new Caller(true, null));
    }

    @Test
    void laCommandeDUnAutreLaboratoireEstIntrouvable() throws Exception {
        when(orders.get(eq(42L), eq(new Caller(false, 7L))))
                .thenThrow(new BusinessException("ORDER_NOT_FOUND", "Commande introuvable : 42"));

        mvc.perform(get("/api/orders/42").header("Authorization", client(7L)))
                .andExpect(status().isNotFound());
    }

    @Test
    void seulLAdministrationFaitAvancerUneCommande() throws Exception {
        String body = "{\"status\":\"validee\"}";

        mvc.perform(patch("/api/orders/1/status").header("Authorization", client(1L))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(orders, never()).changeStatus(anyLong(), any(), any(), any());

        mvc.perform(patch("/api/orders/1/status").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(orders).changeStatus(eq(1L), eq("validee"), any(), any());
    }

    @Test
    void lExtraitDeFacturationEstReserveALAdministration() throws Exception {
        mvc.perform(get("/api/orders/3/billing").header("Authorization", client(1L)))
                .andExpect(status().isForbidden());
        verify(orders, never()).billingData(anyLong());

        mvc.perform(get("/api/orders/3/billing").header("Authorization", admin()))
                .andExpect(status().isOk());
        verify(orders).billingData(3L);
    }

    @Test
    void unAdministrateurNePassePasCommande() throws Exception {
        mvc.perform(post("/api/orders").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        verify(orders, never()).place(any(), any(), any());
    }

    @Test
    void unClientDemandeCeQueSonLaboratoireARecu() throws Exception {
        when(orders.deliveredRefs(new Caller(false, 7L), List.of("ACN-1", "ACN-2"))).thenReturn(List.of("ACN-2"));

        mvc.perform(post("/api/orders/delivered-refs").header("Authorization", client(7))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"refs\":[\"ACN-1\",\"ACN-2\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("ACN-2"));
        mvc.perform(post("/api/orders/delivered-refs")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"refs\":[\"ACN-1\"]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unJetonClientSansLaboratoireDemandeDeSeReconnecter() throws Exception {
        String outdated = token(SECRET, "client", null, Instant.now().plus(Duration.ofHours(1)));

        mvc.perform(get("/api/orders").header("Authorization", outdated))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_OUTDATED"));
    }

    @Test
    void lHistoriqueDUneCommandeEstReserveALAdministration() throws Exception {
        mvc.perform(get("/api/orders/3/history").header("Authorization", client(7)))
                .andExpect(status().isForbidden());
        verify(orders, never()).history(anyLong());

        when(orders.history(3L)).thenReturn(new ma.labeco.order.api.dto.OrderDtos.OrderHistory(null, List.of(
                new ma.labeco.order.api.dto.OrderDtos.StatusEvent(null, null, "en-attente", "En attente de validation",
                        "client@labo.ma", "Commande passée en ligne", Instant.parse("2026-11-10T08:00:00Z")))));
        mvc.perform(get("/api/orders/3/history").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].actor").value("client@labo.ma"))
                .andExpect(jsonPath("$.events[0].toLabel").value("En attente de validation"));
    }
}
