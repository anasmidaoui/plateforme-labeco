package ma.labeco.catalog.assistant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import ma.labeco.catalog.assistant.AssistantService.Answer;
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

/** Chaque question consomme le quota Gemini : l'assistant exige un compte connecté. */
@WebMvcTest(AssistantController.class)
@Import(SecurityConfig.class)
// HttpClientsConfig, s'il est charge par la tranche web, attend un RestClient.Builder.
@ImportAutoConfiguration(RestClientAutoConfiguration.class)
@TestPropertySource(properties = "labeco.jwt.secret=" + AssistantSecurityTest.SECRET)
class AssistantSecurityTest {

    static final String SECRET = "secret-de-test-catalog-service-32-oct";

    private static final String QUESTION = "{\"question\":\"Avez-vous de l'acétonitrile ?\",\"history\":[]}";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AssistantService assistant;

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
        mvc.perform(post("/api/catalog/assistant").header("Authorization", valid("service"))
                        .contentType(MediaType.APPLICATION_JSON).content(QUESTION))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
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
