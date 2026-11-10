package ma.labeco.catalog.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.util.List;
import ma.labeco.catalog.api.dto.CatalogDtos.Page;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductCard;
import ma.labeco.catalog.application.CatalogQueryService;
import ma.labeco.catalog.assistant.AssistantService.Answer;
import ma.labeco.catalog.assistant.AssistantService.Turn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** La boucle d'outils avec Gemini, sans appel réseau. */
class AssistantServiceTest {

    private final ObjectMapper json = new ObjectMapper();
    private GeminiClient gemini;
    private CatalogQueryService catalog;
    private AssistantService assistant;

    @BeforeEach
    void setUp() {
        gemini = mock(GeminiClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.model()).thenReturn("gemini-test");
        catalog = mock(CatalogQueryService.class);
        assistant = new AssistantService(catalog, json, gemini, "low");
    }

    private JsonNode parse(String raw) throws Exception {
        return json.readTree(raw.replace('\'', '"'));
    }

    private ProductCard acetonitrile() {
        ProductCard card = mock(ProductCard.class);
        when(card.slug()).thenReturn("acetonitrile-hplc");
        when(card.name()).thenReturn("Acétonitrile HPLC");
        when(card.ref()).thenReturn("ACN-2500");
        when(card.price()).thenReturn(new BigDecimal("410.00"));
        when(card.stockStatus()).thenReturn("in-stock");
        return card;
    }

    @Test
    void chercheDansLeCatalogueAvantDeRepondre() throws Exception {
        ProductCard card = acetonitrile();
        when(catalog.search(any())).thenReturn(Page.of(List.of(card), 0, 6, 12));
        when(gemini.generate(any())).thenReturn(
                parse("{'candidates':[{'content':{'role':'model','parts':[{'functionCall':{'id':'c1',"
                        + "'name':'search_catalog','args':{'query':'acetonitrile'}},'thoughtSignature':'SIG'}]},"
                        + "'finishReason':'STOP'}]}"),
                parse("{'candidates':[{'content':{'role':'model','parts':[{'text':'Nous avons ACN-2500.'}]},"
                        + "'finishReason':'STOP'}]}"));

        Answer answer = assistant.ask("Acétonitrile pour HPLC ?", List.of());

        assertThat(answer.text()).isEqualTo("Nous avons ACN-2500.");
        assertThat(answer.productSlugs()).containsExactly("acetonitrile-hplc");
        assertThat(answer.action().q()).isEqualTo("acetonitrile");
        assertThat(answer.action().total()).isEqualTo(12);

        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(gemini, times(2)).generate(sent.capture());
        JsonNode contents = sent.getValue().path("contents");
        // La réponse du modèle repart telle quelle, signature comprise.
        assertThat(contents.path(1).path("role").asText()).isEqualTo("model");
        assertThat(contents.path(1).path("parts").path(0).path("thoughtSignature").asText()).isEqualTo("SIG");
        // Puis le résultat de l'outil, rattaché à l'appel par son id.
        JsonNode result = contents.path(2).path("parts").path(0).path("functionResponse");
        assertThat(contents.path(2).path("role").asText()).isEqualTo("user");
        assertThat(result.path("id").asText()).isEqualTo("c1");
        assertThat(result.path("name").asText()).isEqualTo("search_catalog");
        assertThat(result.path("response").path("total").asLong()).isEqualTo(12);
        assertThat(result.path("response").path("produits").path(0).path("reference").asText()).isEqualTo("ACN-2500");
    }

    @Test
    void envoieLesOutilsLaConsigneEtLeNiveauDeReflexion() throws Exception {
        when(gemini.generate(any())).thenReturn(
                parse("{'candidates':[{'content':{'parts':[{'text':'Bonjour.'}]},'finishReason':'STOP'}]}"));

        assistant.ask("Bonjour", List.of());

        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(gemini).generate(sent.capture());
        JsonNode request = sent.getValue();
        assertThat(request.path("systemInstruction").path("parts").path(0).path("text").asText())
                .contains("LabEco");
        assertThat(request.path("tools").path(0).path("functionDeclarations").findValuesAsText("name"))
                .contains("search_catalog", "get_product");
        assertThat(request.path("generationConfig").path("thinkingConfig").path("thinkingLevel").asText())
                .isEqualTo("low");
    }

    @Test
    void lHistoriqueAlterneUtilisateurEtModele() throws Exception {
        when(gemini.generate(any())).thenReturn(
                parse("{'candidates':[{'content':{'parts':[{'text':'Oui.'}]},'finishReason':'STOP'}]}"));

        assistant.ask("Et en 4 L ?", List.of(
                new Turn("user", "Acétonitrile ?"),
                new Turn("assistant", "Nous avons ACN-2500."),
                new Turn("assistant", "Autre chose ?")));

        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(gemini).generate(sent.capture());
        assertThat(sent.getValue().path("contents").findValuesAsText("role"))
                .containsExactly("user", "model", "user");
    }

    @Test
    void uneDemandeBloqueeParGoogleRecoitUnRefusPoli() throws Exception {
        when(gemini.generate(any())).thenReturn(parse("{'promptFeedback':{'blockReason':'SAFETY'}}"));

        Answer answer = assistant.ask("…", List.of());

        assertThat(answer.text()).isEqualTo(AssistantService.REFUSAL);
        assertThat(answer.productSlugs()).isEmpty();
    }

    @Test
    void lesResumesDeReflexionNeSontPasAffiches() throws Exception {
        when(gemini.generate(any())).thenReturn(parse("{'candidates':[{'content':{'parts':["
                + "{'text':'Je réfléchis…','thought':true},{'text':'Réponse.'}]},'finishReason':'STOP'}]}"));

        assertThat(assistant.ask("Question", List.of()).text()).isEqualTo("Réponse.");
    }
}
