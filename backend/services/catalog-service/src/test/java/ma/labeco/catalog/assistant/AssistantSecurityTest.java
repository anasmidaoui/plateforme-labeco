package ma.labeco.catalog.assistant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import ma.labeco.catalog.assistant.AssistantService.Answer;
import ma.labeco.catalog.config.SecurityConfig;
import ma.labeco.common.security.ServiceNames;
import ma.labeco.common.security.TokenFixtures;
import org.junit.jupiter.api.Test;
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

/** Chaque question consomme le quota Gemini : l'assistant exige un compte connecté. */
@WebMvcTest(AssistantController.class)
@Import(SecurityConfig.class)
// HttpClientsConfig, s'il est charge par la tranche web, attend un RestClient.Builder.
@ImportAutoConfiguration(RestClientAutoConfiguration.class)
class AssistantSecurityTest {

    /** Clés publiques d'identity-service : le JWKS simulé des tests, qui publie la clé de test. */
    @DynamicPropertySource
    static void identityKeys(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.jwk-set-uri", TokenFixtures::jwksUri);
    }

    private static final String QUESTION = "{\"question\":\"Avez-vous de l'acétonitrile ?\",\"history\":[]}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AssistantService assistant;

    /** Session RS256 d'identity-service (clé de test). */
    private static String token(String role, Instant expiresAt) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role)
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt));
    }

    private static String valid(String role) {
        return token(role, Instant.now().plus(Duration.ofHours(1)));
    }

    @Test
    void unVisiteurSansCompteEstInviteASeConnecter() throws Exception {
        mvc.perform(post("/api/catalog/assistant").contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.detail").value("Connectez-vous à votre espace client pour continuer."));
        verify(assistant, never()).ask(anyString(), any());
    }

    @Test
    void uneSessionExpireeEstRefusee() throws Exception {
        String expired = token("client", Instant.now().minus(Duration.ofMinutes(5)));

        mvc.perform(post("/api/catalog/assistant").header("Authorization", expired)
                        .contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isUnauthorized());
        verify(assistant, never()).ask(anyString(), any());
    }

    @Test
    void unJetonDeServiceNOuvrePasLAssistant() throws Exception {
        // Signé RS256 par identity-service, mais pas une session : refusé dès l'authentification (401).
        String service = TokenFixtures.bearer(TokenFixtures.serviceClaims(ServiceNames.CATALOG,
                ServiceNames.PRICING, "pricing:read"));
        for (String token : new String[] {service, valid("service")}) {
            mvc.perform(post("/api/catalog/assistant").header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        }
        verify(assistant, never()).ask(anyString(), any());
    }

    @Test
    void unClientConnecteObtientUneReponse() throws Exception {
        when(assistant.isEnabled()).thenReturn(true);
        when(assistant.ask(anyString(), any())).thenReturn(new Answer("Oui, en flacon de 2,5 L.", List.of(), null));

        mvc.perform(post("/api/catalog/assistant").header("Authorization", valid("client"))
                        .contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Oui, en flacon de 2,5 L."));
    }
}
