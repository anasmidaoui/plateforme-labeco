package ma.labeco.catalog.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import ma.labeco.catalog.api.dto.CatalogDtos.Page;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductCard;
import ma.labeco.catalog.application.CatalogQueryService;
import ma.labeco.catalog.assistant.AssistantService.Answer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Vrai appel à Gemini, avec un catalogue simulé : vérifie que Google accepte
 * le format des requêtes (outils, réponse renvoyée avec ses signatures).
 * Ne tourne que si GEMINI_API_KEY est fournie ; ne coûte que quelques appels.
 *
 * <pre>GEMINI_API_KEY=… mvn -pl services/catalog-service test -Dtest=GeminiLiveTest</pre>
 */
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
class GeminiLiveTest {

    @Test
    void repondEnCherchantDansLeCatalogue() {
        String model = System.getenv().getOrDefault("GEMINI_MODEL", "gemini-3.5-flash-lite");
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(5000);
        timeouts.setReadTimeout(30000);
        GeminiClient gemini = new GeminiClient(RestClient.builder()
                .baseUrl("https://generativelanguage.googleapis.com")
                .requestFactory(timeouts)
                .build(), System.getenv("GEMINI_API_KEY"), model);

        ProductCard card = mock(ProductCard.class);
        when(card.slug()).thenReturn("acetonitrile-hplc-2-5-l");
        when(card.name()).thenReturn("Acétonitrile qualité HPLC, flacon de 2,5 L");
        when(card.ref()).thenReturn("ACN-HPLC-2500");
        when(card.brand()).thenReturn("VWR Chemicals");
        when(card.cas()).thenReturn("75-05-8");
        when(card.price()).thenReturn(new BigDecimal("412.00"));
        when(card.stockStatus()).thenReturn("in-stock");
        when(card.leadTime()).thenReturn("48h");
        CatalogQueryService catalog = mock(CatalogQueryService.class);
        when(catalog.search(any())).thenReturn(Page.of(List.of(card), 0, 6, 1));

        AssistantService assistant = new AssistantService(catalog, new ObjectMapper(), gemini, "low");
        Answer answer = assistant.ask("Avez-vous de l'acétonitrile pour la HPLC ? Quel prix ?", List.of());

        System.out.println("Modèle " + model + " → " + answer.text());
        assertThat(answer.text()).isNotBlank().isNotEqualTo(AssistantService.REFUSAL);
        verify(catalog, atLeastOnce()).search(any());
        assertThat(answer.productSlugs()).contains("acetonitrile-hplc-2-5-l");
    }
}
