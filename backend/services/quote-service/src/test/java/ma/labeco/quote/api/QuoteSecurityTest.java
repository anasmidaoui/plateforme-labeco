package ma.labeco.quote.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import ma.labeco.common.security.Caller;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteView;
import ma.labeco.quote.application.QuoteService;
import ma.labeco.quote.config.SecurityConfig;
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

/** Demander un devis est ouvert a tous ; lire exige un compte ; traiter, l'administration. */
@WebMvcTest(QuoteController.class)
@Import(SecurityConfig.class)
class QuoteSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    private static final String REQUEST = """
            {"company":"Mikafarm","ice":"001536409000074","contactName":"Anas El Midaoui",
             "email":"anas@mikafarm.ma","phone":"+212 6 00 00 00 00","deliveryCity":"Oujda",
             "lines":[{"ref":"CHEM-ACN-025","label":"Acétonitrile HPLC 2,5 L","quantity":6}]}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private QuoteService quotes;

    /** Session RS256 d'identity-service (clé de test) ; le laboratoire pour un client. */
    private static String token(String role, Long org) {
        JwtClaimsSet.Builder claims = TokenFixtures.sessionClaims(role);
        if (org != null) {
            claims.claim(JwtKeys.ORG_CLAIM, org);
        }
        return TokenFixtures.bearer(claims);
    }

    private static QuoteView quote() {
        return new QuoteView("1", "DEV-2026-0001", "2026-11-08", null, "brouillon", "Mikafarm", List.of(),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "Anas El Midaoui", "anas@mikafarm.ma", null, null,
                null, "Oujda", null, null, null, false, "2026-11-08T10:00:00Z", null);
    }

    @Test
    void unVisiteurDemandeUnDevisSansCompte() throws Exception {
        when(quotes.submit(any(), isNull())).thenReturn(quote());

        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference").value("DEV-2026-0001"));
    }

    @Test
    void unClientConnecteRattacheLaDemandeASonLaboratoire() throws Exception {
        when(quotes.submit(any(), eq(new Caller(false, 3L)))).thenReturn(quote());

        mvc.perform(post("/api/quotes").header("Authorization", token("client", 3L))
                        .contentType(MediaType.APPLICATION_JSON).content(REQUEST))
                .andExpect(status().isCreated());
        verify(quotes).submit(any(), eq(new Caller(false, 3L)));
    }

    @Test
    void uneDemandeSansEmailEstRefuseeAvecUnMessageLisible() throws Exception {
        mvc.perform(post("/api/quotes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"company\":\"Mikafarm\",\"contactName\":\"Anas\",\"email\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Indiquez une adresse e-mail."));
    }

    @Test
    void lireLesDevisExigeUnCompte() throws Exception {
        mvc.perform(get("/api/quotes")).andExpect(status().isUnauthorized());

        when(quotes.list(new Caller(false, 3L))).thenReturn(List.of(quote()));
        mvc.perform(get("/api/quotes").header("Authorization", token("client", 3L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reference").value("DEV-2026-0001"));
    }

    @Test
    void seuleLAdministrationTraiteUnDevis() throws Exception {
        String body = "{\"status\":\"envoyee\",\"amountHt\":12500,\"discountPct\":5}";
        mvc.perform(patch("/api/quotes/1").header("Authorization", token("client", 3L))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        verify(quotes, never()).update(anyLong(), any());

        when(quotes.update(eq(1L), any())).thenReturn(quote());
        mvc.perform(patch("/api/quotes/1").header("Authorization", token("admin", null))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    // --- Sessions refusées, jetons de service refusés ---------------------------------

    static List<TokenFixtures.Rejected> rejectedSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.clientClaims(3L).build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedSessions")
    void uneSessionInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(get("/api/quotes").header("Authorization", "Bearer " + session.token()))
                .andExpect(status().isUnauthorized());
        verify(quotes, never()).list(any());
    }

    @Test
    void unJetonDeServiceNeLitNiNeTraiteLesDevis() throws Exception {
        String service = TokenFixtures.bearer(TokenFixtures.serviceClaims(ServiceNames.CATALOG, ServiceNames.PRICING,
                "pricing:read"));
        mvc.perform(get("/api/quotes").header("Authorization", service)).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/quotes/1").header("Authorization", service)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"envoyee\"}"))
                .andExpect(status().isUnauthorized());
        verify(quotes, never()).list(any());
        verify(quotes, never()).update(anyLong(), any());
    }
}
