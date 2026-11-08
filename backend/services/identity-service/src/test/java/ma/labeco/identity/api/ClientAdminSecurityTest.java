package ma.labeco.identity.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.identity.api.dto.ClientDtos.ClientDeletion;
import ma.labeco.identity.api.dto.ClientDtos.ClientView;
import ma.labeco.identity.application.ClientAdminService;
import ma.labeco.identity.config.SecurityConfig;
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

/** Lister, desactiver et supprimer des comptes clients : l'administration seulement. */
@WebMvcTest(ClientAdminController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + ClientAdminSecurityTest.SECRET)
class ClientAdminSecurityTest {

    static final String SECRET = "secret-de-test-identity-clients-32-oc";

    private static final String BASE = "/api/identity/admin/clients";
    private static final UUID SALMA = UUID.fromString("7a1c5e0e-2b8f-4c61-9d0a-3f5b2c8e1d47");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientAdminService clients;

    private static String token(String role) {
        Instant expiresAt = Instant.now().plus(Duration.ofHours(1));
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

    private static ClientView salma(boolean active) {
        return new ClientView(SALMA.toString(), "client@labeco.ma", "Salma", "El Amrani", null, null,
                "proprietaire", "Laboratoire Al Madina Analyses", "001842697000054", "Casablanca", "active",
                new BigDecimal("250000.00"), 30, 1, active, "2026-01-05 09:30", null);
    }

    @Test
    void lAdministrationValideLeLaboratoireAvecSonEncours() throws Exception {
        when(clients.validateOrganization(SALMA, new BigDecimal("50000"), 30)).thenReturn(salma(true));
        mvc.perform(post(BASE + "/" + SALMA + "/organization/validation").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"creditLimit\":50000,\"paymentTermsDays\":30}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationStatus").value("active"));
    }

    @Test
    void unClientNeValidePasSonPropreLaboratoire() throws Exception {
        mvc.perform(post(BASE + "/" + SALMA + "/organization/validation").header("Authorization", token("client"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"creditLimit\":50000,\"paymentTermsDays\":30}"))
                .andExpect(status().isForbidden());
        verify(clients, never()).validateOrganization(any(), any(), anyInt());
    }

    @Test
    void unEncoursNegatifEstRefuseAvecUnMessageLisible() throws Exception {
        mvc.perform(post(BASE + "/" + SALMA + "/organization/validation").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"creditLimit\":-1,\"paymentTermsDays\":30}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("L'encours autorisé ne peut pas être négatif."));
        verify(clients, never()).validateOrganization(any(), any(), anyInt());
    }

    @Test
    void unClientNePeutNiListerNiSupprimerDesComptes() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE).header("Authorization", token("client"))).andExpect(status().isForbidden());
        mvc.perform(delete(BASE + "/" + SALMA).header("Authorization", token("client")))
                .andExpect(status().isForbidden());
        mvc.perform(patch(BASE + "/" + SALMA + "/active").header("Authorization", token("client"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isForbidden());
        verify(clients, never()).list();
        verify(clients, never()).delete(any());
        verify(clients, never()).setActive(any(), anyBoolean());
    }

    @Test
    void lAdministrationListeLesClients() throws Exception {
        when(clients.list()).thenReturn(List.of(salma(true)));
        mvc.perform(get(BASE).header("Authorization", token("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value("client@labeco.ma"))
                .andExpect(jsonPath("$[0].active").value(true));
    }

    @Test
    void lAdministrationDesactiveUnClient() throws Exception {
        when(clients.setActive(SALMA, false)).thenReturn(salma(false));
        mvc.perform(patch(BASE + "/" + SALMA + "/active").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void sansValeurActiveLaDemandeEstRefusee() throws Exception {
        mvc.perform(patch(BASE + "/" + SALMA + "/active").header("Authorization", token("admin"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verify(clients, never()).setActive(any(), anyBoolean());
    }

    @Test
    void lAdministrationSupprimeUnClient() throws Exception {
        when(clients.delete(SALMA))
                .thenReturn(new ClientDeletion("client@labeco.ma", "Laboratoire Al Madina Analyses", true));
        mvc.perform(delete(BASE + "/" + SALMA).header("Authorization", token("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationDeleted").value(true));
    }

    @Test
    void unCompteDejaSupprimeRepond404() throws Exception {
        when(clients.delete(SALMA)).thenThrow(new BusinessException("CLIENT_NOT_FOUND", "Compte client introuvable."));
        mvc.perform(delete(BASE + "/" + SALMA).header("Authorization", token("admin")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CLIENT_NOT_FOUND"));
    }
}
