package ma.labeco.inventory.api;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.inventory.config.SecurityConfig;
import ma.labeco.inventory.infrastructure.WarehouseRepository;
import ma.labeco.inventory.infrastructure.WarehouseRepository.WarehouseView;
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

/** Les depots se gerent depuis la console : administration seulement, depot vide pour le supprimer. */
@WebMvcTest(AdminWarehouseController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + AdminWarehouseSecurityTest.SECRET)
class AdminWarehouseSecurityTest {

    static final String SECRET = "secret-de-test-inventory-depots-32oc";

    private static final String BASE = "/api/inventory/admin/warehouses";
    private static final String OUJDA = "{\"code\":\" ojd \",\"name\":\"Dépôt de l'Oriental\",\"city\":\"Oujda\"}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private WarehouseRepository warehouses;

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
    void unClientNeGerePasLesDepots() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE).header("Authorization", token("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(OUJDA))
                .andExpect(status().isForbidden());
        verify(warehouses, never()).create(anyString(), anyString(), anyString());
    }

    @Test
    void lAdministrationCreeUnDepotCodeNormalise() throws Exception {
        when(warehouses.codeTaken("OJD")).thenReturn(false);
        when(warehouses.find("OJD")).thenReturn(Optional.of(new WarehouseView("OJD", "Dépôt de l'Oriental", "Oujda", 0, 0, 0)));

        mvc.perform(post(BASE).header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(OUJDA))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("OJD"));
        verify(warehouses).create("OJD", "Dépôt de l'Oriental", "Oujda");
    }

    @Test
    void unCodeDejaPrisEstRefuse() throws Exception {
        when(warehouses.codeTaken("OJD")).thenReturn(true);

        mvc.perform(post(BASE).header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content(OUJDA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WAREHOUSE_EXISTS"));
        verify(warehouses, never()).create(anyString(), anyString(), anyString());
    }

    @Test
    void unCodeInvalideEstRefuseAvecUnMessageLisible() throws Exception {
        mvc.perform(post(BASE).header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"dépôt central\",\"name\":\"X\",\"city\":\"Oujda\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Code de dépôt invalide")));
    }

    @Test
    void unDepotQuiContientDuStockNeSeSupprimePas() throws Exception {
        when(warehouses.find("OJD")).thenReturn(Optional.of(new WarehouseView("OJD", "Dépôt de l'Oriental", "Oujda", 3, 42, 0)));

        mvc.perform(delete(BASE + "/OJD").header("Authorization", token("admin")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WAREHOUSE_NOT_EMPTY"));
        verify(warehouses, never()).delete(anyString());
    }

    @Test
    void unDepotVideSeSupprime() throws Exception {
        when(warehouses.find("OJD")).thenReturn(Optional.of(new WarehouseView("OJD", "Dépôt de l'Oriental", "Oujda", 0, 0, 0)));
        when(warehouses.openReservations("OJD")).thenReturn(0);

        mvc.perform(delete(BASE + "/ojd").header("Authorization", token("admin")))
                .andExpect(status().isNoContent());
        verify(warehouses).delete("OJD");
    }

    @Test
    void laListeEstLisibleParLAdministration() throws Exception {
        when(warehouses.list()).thenReturn(List.of());
        mvc.perform(get(BASE).header("Authorization", token("admin"))).andExpect(status().isOk());
    }
}
