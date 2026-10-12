package ma.labeco.billing.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.billing.application.InvoiceService;
import ma.labeco.billing.config.SecurityConfig;
import ma.labeco.common.security.Caller;
import ma.labeco.common.security.JwtKeys;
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

/** Regles d'acces aux factures, avec de vrais jetons signes. */
@WebMvcTest(InvoiceController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + InvoiceSecurityTest.SECRET)
class InvoiceSecurityTest {

    static final String SECRET = "secret-de-test-billing-service-32-oct";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private InvoiceService invoices;

    private static String token(String role, Long org) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(UUID.randomUUID().toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(Duration.ofHours(1)))
                .claim(JwtKeys.ROLE_CLAIM, role);
        if (org != null) {
            claims.claim(JwtKeys.ORG_CLAIM, org);
        }
        var key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return "Bearer " + JwtKeys.encoder(key).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
    }

    @Test
    void sansJetonLesFacturesSontRefusees() throws Exception {
        mvc.perform(get("/api/invoices"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Connectez-vous pour accéder à vos factures."));
    }

    @Test
    void unClientListeLesFacturesDeSonLaboratoire() throws Exception {
        mvc.perform(get("/api/invoices").header("Authorization", token("client", 4L))).andExpect(status().isOk());
        verify(invoices).list(new Caller(false, 4L));

        mvc.perform(get("/api/invoices/encours").header("Authorization", token("client", 4L)))
                .andExpect(status().isOk());
        verify(invoices).outstanding(new Caller(false, 4L));
    }

    @Test
    void seuleLAdministrationEmetUneFacture() throws Exception {
        mvc.perform(post("/api/invoices").header("Authorization", token("client", 4L))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":7}"))
                .andExpect(status().isForbidden());
        verify(invoices, never()).issue(anyLong(), anyString());

        String admin = token("admin", null);
        mvc.perform(post("/api/invoices").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":7}"))
                .andExpect(status().isCreated());
        // Le jeton de l'admin est relaye a order-service, sans le prefixe Bearer.
        verify(invoices).issue(eq(7L), eq(admin.substring("Bearer ".length())));
    }

    @Test
    void seuleLAdministrationRegleOuAnnuleUneFacture() throws Exception {
        String body = "{\"status\":\"payee\",\"note\":\"VIR-1188\"}";
        mvc.perform(patch("/api/invoices/3/status").header("Authorization", token("client", 4L))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        verify(invoices, never()).close(anyLong(), any(), any());

        mvc.perform(patch("/api/invoices/3/status").header("Authorization", token("admin", null))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(invoices).close(3L, "payee", "VIR-1188");
    }
}
