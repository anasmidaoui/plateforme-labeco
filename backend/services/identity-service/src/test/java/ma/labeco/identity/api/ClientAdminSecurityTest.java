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
import java.util.List;
import java.util.UUID;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.security.JwtKeys;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.identity.api.dto.ClientDtos.ClientDeletion;
import ma.labeco.identity.api.dto.ClientDtos.ClientView;
import ma.labeco.identity.application.ClientAdminService;
import ma.labeco.identity.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Lister, desactiver et supprimer des comptes clients : l'administration
 * seulement. Sessions RS256 signees par la cle de test d'identity-service.
 */
@WebMvcTest(ClientAdminController.class)
@Import(SecurityConfig.class)
class ClientAdminSecurityTest {

    /** identity-service signe et verifie avec la cle de test des fixtures, pas une cle temporaire. */
    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.rsa.private-key-path", TokenFixtures::identityPrivateKeyFile);
    }

    private static final String BASE = "/api/identity/admin/clients";
    private static final UUID SALMA = UUID.fromString("7a1c5e0e-2b8f-4c61-9d0a-3f5b2c8e1d47");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ClientAdminService clients;

    private static String token(String role) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role));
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

    // --- Jetons refuses sur l'administration -------------------------------------------

    @Test
    void unJetonDeServiceNOuvrePasLAdministration() throws Exception {
        String pricing = TokenFixtures.sign(TokenFixtures.serviceClaims(ServiceNames.CATALOG, ServiceNames.PRICING,
                "pricing:read"));
        String forTheApi = TokenFixtures.sign(TokenFixtures.serviceClaims(ServiceNames.CATALOG,
                JwtKeys.SESSION_AUDIENCE, "pricing:read"));

        mvc.perform(get(BASE).header("Authorization", "Bearer " + pricing)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE).header("Authorization", "Bearer " + forTheApi)).andExpect(status().isUnauthorized());
        verify(clients, never()).list();
    }

    static List<TokenFixtures.Rejected> rejectedAdminSessions() {
        return TokenFixtures.rejectedSessions(TokenFixtures.adminClaims().build());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rejectedAdminSessions")
    void uneSessionAdministrateurInvalideEstRefusee401(TokenFixtures.Rejected session) throws Exception {
        mvc.perform(get(BASE).header("Authorization", "Bearer " + session.token()))
                .andExpect(status().isUnauthorized());
        verify(clients, never()).list();
    }
}
