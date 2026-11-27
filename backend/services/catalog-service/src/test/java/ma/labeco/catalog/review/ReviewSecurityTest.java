package ma.labeco.catalog.review;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import ma.labeco.catalog.config.SecurityConfig;
import ma.labeco.catalog.review.ReviewDtos.MyReview;
import ma.labeco.catalog.review.ReviewDtos.PublicReview;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Lire les avis : tout le monde ; en écrire : un client ; les modérer : l'administration. */
@WebMvcTest({ReviewController.class, ReviewAdminController.class})
@Import(SecurityConfig.class)
// HttpClientsConfig, s'il est charge par la tranche web, attend un RestClient.Builder.
@ImportAutoConfiguration(RestClientAutoConfiguration.class)
class ReviewSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    private static final String REVIEW = "{\"rating\":5,\"title\":\"Très pur\",\"body\":\"Aucun pic parasite.\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReviewService reviews;

    /** Session RS256 d'identity-service (clé de test), pour l'auteur des avis. */
    private static String token(String role, Long org) {
        JwtClaimsSet.Builder claims = TokenFixtures.sessionClaims(role)
                .subject("7d1f6a52-3c1e-4c5b-9b55-0d3c2e1f0a11");
        if (org != null) {
            claims.claim(JwtKeys.ORG_CLAIM, org);
        }
        return TokenFixtures.bearer(claims);
    }

    @Test
    void lesAvisPubliesSontPublics() throws Exception {
        when(reviews.published("acetonitrile")).thenReturn(List.of(new PublicReview(1, 5, null,
                "Aucun pic parasite.", "Laboratoire d'analyses médicales — Casablanca", LocalDate.of(2026, 11, 10))));

        mvc.perform(get("/api/catalog/products/acetonitrile/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].author").value("Laboratoire d'analyses médicales — Casablanca"))
                .andExpect(jsonPath("$[0].date").value("2026-11-10"));
    }

    @Test
    void ecrireUnAvisExigeUneConnexion() throws Exception {
        mvc.perform(put("/api/catalog/my-reviews/acetonitrile").contentType(MediaType.APPLICATION_JSON).content(REVIEW))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(get("/api/catalog/my-reviews/acetonitrile"))
                .andExpect(status().isUnauthorized());
        verify(reviews, never()).submit(anyString(), any(), any());
    }

    @Test
    void unClientConnecteEcritSonAvis() throws Exception {
        when(reviews.submit(eq("acetonitrile"), any(), any())).thenReturn(new MyReview(true, null));

        mvc.perform(put("/api/catalog/my-reviews/acetonitrile").header("Authorization", token("client", 7L))
                        .contentType(MediaType.APPLICATION_JSON).content(REVIEW))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(true));
    }

    @Test
    void uneNoteHorsBornesEstRefuseeAvecUnMessageLisible() throws Exception {
        mvc.perform(put("/api/catalog/my-reviews/acetonitrile").header("Authorization", token("client", 7L))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":6,\"body\":\"Aucun pic parasite.\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Choisissez une note de 1 à 5 étoiles."));
        verify(reviews, never()).submit(anyString(), any(), any());
    }

    @Test
    void unProduitNonRecuEstRefuseEn403() throws Exception {
        when(reviews.submit(eq("acetonitrile"), any(), any())).thenThrow(new BusinessException("NOT_DELIVERED",
                "Vous pourrez noter ce produit une fois une commande le contenant livrée à votre laboratoire."));

        mvc.perform(put("/api/catalog/my-reviews/acetonitrile").header("Authorization", token("client", 7L))
                        .contentType(MediaType.APPLICATION_JSON).content(REVIEW))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_DELIVERED"));
    }

    @Test
    void laModerationEstReserveeALAdministration() throws Exception {
        mvc.perform(get("/api/catalog/admin/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/catalog/admin/reviews").header("Authorization", token("client", 7L)))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/catalog/admin/reviews/3/status").header("Authorization", token("client", 7L))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"published\"}"))
                .andExpect(status().isForbidden());
        verify(reviews, never()).moderate(any(Long.class), anyString());

        when(reviews.forModeration("pending")).thenReturn(List.of());
        mvc.perform(get("/api/catalog/admin/reviews").param("status", "pending")
                        .header("Authorization", token("admin", null)))
                .andExpect(status().isOk());
    }
}
