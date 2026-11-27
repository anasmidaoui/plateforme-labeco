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

import java.util.List;
import ma.labeco.billing.application.InvoiceService;
import ma.labeco.billing.config.SecurityConfig;
import ma.labeco.common.security.Caller;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Regles d'acces aux factures, avec de vrais jetons signes. */
@WebMvcTest(InvoiceController.class)
@Import(SecurityConfig.class)
class InvoiceSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private InvoiceService invoices;

    /** Session RS256 d'identity-service (clé de test) ; le laboratoire pour un client. */
    private static String token(String role, Long org) {
        JwtClaimsSet.Builder claims = TokenFixtures.sessionClaims(role);
        if (org != null) {
            claims.claim(JwtKeys.ORG_CLAIM, org);
        }
        return TokenFixtures.bearer(claims);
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

    // --- Sessions refusées, jetons de service refusés ---------------------------------

    static List<TokenFixtures.Rejected> rejectedSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedSessions")
    void uneSessionInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(post("/api/invoices").header("Authorization", "Bearer " + session.token()).contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":7}"))
                .andExpect(status().isUnauthorized());
        verify(invoices, never()).issue(anyLong(), anyString());
    }

    @Test
    void unJetonDeServiceNOuvreNiLesFacturesNiLeurEmission() throws Exception {
        String service = TokenFixtures.bearer(TokenFixtures.serviceClaims(ServiceNames.ORDER, ServiceNames.INVENTORY,
                "inventory:reserve"));
        mvc.perform(get("/api/invoices").header("Authorization", service)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/invoices").header("Authorization", service)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"orderId\":7}"))
                .andExpect(status().isUnauthorized());
        verify(invoices, never()).list(any());
        verify(invoices, never()).issue(anyLong(), anyString());
    }
}
