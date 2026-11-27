package ma.labeco.catalog.admin;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductUpdate;
import ma.labeco.catalog.api.CatalogController;
import ma.labeco.catalog.application.CatalogQueryService;
import ma.labeco.catalog.config.SecurityConfig;
import ma.labeco.catalog.infrastructure.CatalogRepository.BrandLogo;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Le catalogue reste public, sa gestion est reservee a l'administration. */
@WebMvcTest({AdminCatalogController.class, CatalogController.class})
@Import(SecurityConfig.class)
// HttpClientsConfig, s'il est charge par la tranche web, attend un RestClient.Builder.
@ImportAutoConfiguration(RestClientAutoConfiguration.class)
class AdminCatalogSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    private static final String BODY = """
            {"name":"Acétonitrile HPLC","shortName":"Acétonitrile","brand":"VWR","categorySlug":"solvants",
             "cas":"75-05-8","highlights":["Gradient"],"keywords":["hplc"],"isNew":true,"isPromo":false}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CatalogAdminService admin;

    @MockitoBean
    private CatalogQueryService catalog;

    /** Session RS256 d'identity-service (clé de test), avec l'e-mail que le journal des modifications retient. */
    private static String token(String role, Instant expiresAt) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role)
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt)
                .claim(JwtKeys.EMAIL_CLAIM, role + "@labeco.ma"));
    }

    private static String valid(String role) {
        return token(role, Instant.now().plus(Duration.ofHours(1)));
    }

    @Test
    void leCatalogueResteOuvertMemeAvecUnJetonPerime() throws Exception {
        when(catalog.divisions()).thenReturn(List.of());
        String expired = token("client", Instant.now().minus(Duration.ofMinutes(5)));

        mvc.perform(get("/api/catalog/categories")).andExpect(status().isOk());
        mvc.perform(get("/api/catalog/categories").header("Authorization", expired)).andExpect(status().isOk());
    }

    @Test
    void leLogoDUneMarqueEstPublicEtSeGardeEnCache() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G'};
        when(catalog.brandLogo("asus")).thenReturn(Optional.of(new BrandLogo(png, "image/png")));

        mvc.perform(get("/api/catalog/brands/asus/logo"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(png))
                .andExpect(header().string("Cache-Control", containsString("immutable")));
        mvc.perform(get("/api/catalog/brands/sans-logo/logo")).andExpect(status().isNotFound());
    }

    @Test
    void laGestionExigeUnCompteAdministrateur() throws Exception {
        mvc.perform(put("/api/catalog/admin/products/acetonitrile")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(admin, never()).update(any(), any(), any());
    }

    @Test
    void lAdministrationModifieUneFiche() throws Exception {
        when(admin.update(eq("acetonitrile"), any(), any())).thenReturn(new AdminProduct("1", "acetonitrile",
                "Acétonitrile HPLC", "Acétonitrile", "VWR", "solvants", "Solvants", "chimie", "75-05-8", null, null,
                null, List.of("Gradient"), List.of("hplc"), true, false, true, null, List.of()));

        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isNew").value(true))
                .andExpect(jsonPath("$.isPromo").value(false));
        // L'auteur de la modification, lu dans le jeton, part à l'historique de la fiche.
        verify(admin).update(eq("acetonitrile"), eq(new ProductUpdate("Acétonitrile HPLC", "Acétonitrile", "VWR",
                "solvants", "75-05-8", null, null, null, List.of("Gradient"), List.of("hplc"), true, false)),
                eq("admin@labeco.ma"));
    }

    /**
     * Le navigateur joint Origin a chaque ecriture. Derriere nginx, la console
     * (port 8090) arrive sans son port : l'ancienne regle CORS y voyait une
     * origine etrangere et repondait 403 « Invalid CORS request ».
     */
    @Test
    void uneEcritureDeLaConsoleAvecSonOrigineNestPasRefusee() throws Exception {
        when(admin.update(eq("acetonitrile"), any(), any())).thenReturn(new AdminProduct("1", "acetonitrile",
                "Acétonitrile HPLC", "Acétonitrile", "VWR", "solvants", "Solvants", "chimie", "75-05-8", null, null,
                null, List.of("Gradient"), List.of("hplc"), true, false, true, null, List.of()));

        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("admin"))
                        .header("Origin", "http://localhost:8090")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());
    }

    @Test
    void lHistoriqueDUneFicheEstReserveALAdministration() throws Exception {
        when(admin.history("acetonitrile")).thenReturn(new AdminDtos.ProductHistory("acetonitrile",
                "Acétonitrile HPLC", true, Instant.parse("2026-01-05T10:00:00Z"), Instant.parse("2026-11-10T08:00:00Z"),
                List.of(new AdminDtos.ProductEvent(1, "updated", "admin@labeco.ma",
                        List.of(new AdminDtos.FieldChange("Marque", "VWR", "Merck")),
                        Instant.parse("2026-11-10T08:00:00Z")))));

        mvc.perform(get("/api/catalog/admin/products/acetonitrile/history").header("Authorization", valid("client")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/catalog/admin/products/acetonitrile/history").header("Authorization", valid("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].actor").value("admin@labeco.ma"))
                .andExpect(jsonPath("$.events[0].changes[0].before").value("VWR"))
                .andExpect(jsonPath("$.events[0].changes[0].after").value("Merck"));
    }

    @Test
    void uneFicheSansNomEstRefuseeAvecUnMessageLisible() throws Exception {
        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \",\"shortName\":\"A\",\"categorySlug\":\"solvants\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La désignation est obligatoire."));
    }

    // --- Jetons refusés sur la gestion du catalogue ---------------------------------

    @Test
    void unJetonDeServiceNOuvrePasLaGestion() throws Exception {
        String service = TokenFixtures.bearer(TokenFixtures.serviceClaims(ServiceNames.CATALOG,
                ServiceNames.INVENTORY, "inventory:read"));
        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", service)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        verify(admin, never()).update(any(), any(), any());
    }

    static List<TokenFixtures.Rejected> rejectedAdminSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedAdminSessions")
    void uneSessionAdministrateurInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(put("/api/catalog/admin/products/acetonitrile")
                        .header("Authorization", "Bearer " + session.token())
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verify(admin, never()).update(any(), any(), any());
    }
}
