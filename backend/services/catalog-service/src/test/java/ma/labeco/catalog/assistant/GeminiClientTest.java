package ma.labeco.catalog.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import ma.labeco.catalog.assistant.GeminiClient.GeminiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GeminiClientTest {

    private static final String URL = "https://gemini.test/v1beta/models/gemini-test:generateContent";

    private MockRestServiceServer server;
    private GeminiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://gemini.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GeminiClient(builder.build(), " cle-test ", "gemini-test");
    }

    @Test
    void laCleVoyageDansLEnTeteJamaisDansLUrl() {
        server.expect(requestTo(URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-goog-api-key", "cle-test"))
                .andRespond(withSuccess("{\"candidates\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.generate(new ObjectMapper().createObjectNode()).has("candidates")).isTrue();
        server.verify();
    }

    @Test
    void unQuotaDepasseRemonteAvecSonStatut() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\"}}"));

        assertThatThrownBy(() -> client.generate(new ObjectMapper().createObjectNode()))
                .isInstanceOfSatisfying(GeminiException.class, e -> assertThat(e.status()).isEqualTo(429));
    }

    @Test
    void sansCleLAssistantEstDesactive() {
        assertThat(new GeminiClient(RestClient.create(), "  ", "gemini-test").isConfigured()).isFalse();
        assertThat(client.isConfigured()).isTrue();
    }
}
