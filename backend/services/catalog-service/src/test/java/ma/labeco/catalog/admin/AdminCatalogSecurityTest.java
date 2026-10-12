package ma.labeco.catalog.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.ProductUpdate;
import ma.labeco.catalog.api.CatalogController;
import ma.labeco.catalog.application.CatalogQueryService;
import ma.labeco.catalog.config.SecurityConfig;
import ma.labeco.common.security.JwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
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

/** Le catalogue reste public, sa gestion est reservee a l'administration. */
@WebMvcTest({AdminCatalogController.class, CatalogController.class})
@Import(SecurityConfig.class)
// HttpClientsConfig (charge par la tranche web : il porte aussi le CORS) attend un RestClient.Builder.
@ImportAutoConfiguration(RestClientAutoConfiguration.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + AdminCatalogSecurityTest.SECRET)
class AdminCatalogSecurityTest {

    static final String SECRET = "secret-de-test-catalog-service-32-oct";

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

    private static String token(String role, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject("u")
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt)
                .claim(JwtKeys.ROLE_CLAIM, role)
                .build();
        var key = new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        return "Bearer " + JwtKeys.encoder(key).encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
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
    void laGestionExigeUnCompteAdministrateur() throws Exception {
        mvc.perform(put("/api/catalog/admin/products/acetonitrile")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(admin, never()).update(any(), any());
    }

    @Test
    void lAdministrationModifieUneFiche() throws Exception {
        when(admin.update(eq("acetonitrile"), any())).thenReturn(new AdminProduct("1", "acetonitrile",
                "Acétonitrile HPLC", "Acétonitrile", "VWR", "solvants", "Solvants", "chimie", "75-05-8", null, null,
                null, List.of("Gradient"), List.of("hplc"), true, false, true, null, List.of()));

        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isNew").value(true))
                .andExpect(jsonPath("$.isPromo").value(false));
        verify(admin).update("acetonitrile", new ProductUpdate("Acétonitrile HPLC", "Acétonitrile", "VWR",
                "solvants", "75-05-8", null, null, null, List.of("Gradient"), List.of("hplc"), true, false));
    }

    @Test
    void uneFicheSansNomEstRefuseeAvecUnMessageLisible() throws Exception {
        mvc.perform(put("/api/catalog/admin/products/acetonitrile").header("Authorization", valid("admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \",\"shortName\":\"A\",\"categorySlug\":\"solvants\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("La désignation est obligatoire."));
    }
}
