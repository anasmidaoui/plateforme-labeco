package ma.labeco.identity.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import ma.labeco.common.security.TokenFixtures;
import ma.labeco.identity.api.dto.ContactDtos.ContactReceipt;
import ma.labeco.identity.application.ContactService;
import ma.labeco.identity.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Ecrire au service client est ouvert a tous ; lire les messages, a l'administration. */
@WebMvcTest(ContactController.class)
@Import(SecurityConfig.class)
class ContactSecurityTest {

    /** identity-service signe et verifie avec la cle de test des fixtures, pas une cle temporaire. */
    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry registry) {
        registry.add("labeco.jwt.rsa.private-key-path", TokenFixtures::identityPrivateKeyFile);
    }

    private static final String MESSAGE = """
            {"subject":"sav","name":"Salma El Amrani","email":"salma@almadina.ma",
             "message":"Étalonnage de la centrifugeuse NovaSpin"}
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ContactService contact;

    private static String token(String role, Instant expiresAt) {
        return TokenFixtures.bearer(TokenFixtures.sessionClaims(role)
                .issuedAt(expiresAt.minus(Duration.ofHours(8)))
                .expiresAt(expiresAt));
    }

    @Test
    void unVisiteurEcritAuServiceClientMemeAvecUnJetonPerime() throws Exception {
        when(contact.submit(any())).thenReturn(new ContactReceipt("MSG-2026-00042"));
        String expired = token("client", Instant.now().minus(Duration.ofMinutes(5)));

        mvc.perform(post("/api/contact").header("Authorization", expired)
                        .contentType(MediaType.APPLICATION_JSON).content(MESSAGE))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.reference").value("MSG-2026-00042"));
    }

    @Test
    void unMessageTropCourtEstRefuseAvecUnMessageLisible() throws Exception {
        mvc.perform(post("/api/contact").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subject\":\"sav\",\"name\":\"S\",\"email\":\"s@a.ma\",\"message\":\"Allo\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Votre message doit faire entre 10 et 5 000 caractères."));
        verify(contact, never()).submit(any());
    }

    @Test
    void seuleLAdministrationLitLesMessages() throws Exception {
        Instant later = Instant.now().plus(Duration.ofHours(1));
        mvc.perform(get("/api/contact/messages")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/contact/messages").header("Authorization", token("client", later)))
                .andExpect(status().isForbidden());
        verify(contact, never()).latest();

        when(contact.latest()).thenReturn(List.of());
        mvc.perform(get("/api/contact/messages").header("Authorization", token("admin", later)))
                .andExpect(status().isOk());
    }
}
