package ma.labeco.catalog.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Appel brut à l'API Gemini (Google AI Studio), méthode generateContent.
 *
 * <p>En REST plutôt qu'avec le SDK de Google : une seule méthode sert, et
 * l'assistant renvoie au modèle ses propres réponses telles quelles (avec
 * leurs signatures de raisonnement), ce qui se fait le plus sûrement sur le
 * JSON lui-même.
 *
 * <p>La clé part dans l'en-tête x-goog-api-key, jamais dans l'URL : elle
 * n'apparaît donc dans aucun journal d'accès.
 */
@Component
public class GeminiClient {

    private final RestClient http;
    private final String apiKey;
    private final String model;

    public GeminiClient(@Qualifier("geminiHttp") RestClient http,
                        @Value("${labeco.assistant.api-key:}") String apiKey,
                        @Value("${labeco.assistant.model}") String model) {
        this.http = http;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    public String model() {
        return model;
    }

    /**
     * @return la réponse complète (candidates, promptFeedback…)
     * @throws GeminiException si l'API refuse la requête ou ne répond pas
     */
    public JsonNode generate(ObjectNode request) {
        try {
            JsonNode body = http.post()
                    .uri("/v1beta/models/{model}:generateContent", model)
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(JsonNode.class);
            if (body == null) {
                throw new GeminiException(0, "réponse vide");
            }
            return body;
        } catch (RestClientResponseException e) {
            throw new GeminiException(e.getStatusCode().value(), e.getResponseBodyAsString());
        } catch (RestClientException e) {
            throw new GeminiException(0, e.getMessage());
        }
    }

    /** Échec de l'API Gemini : quota dépassé (429), clé refusée (400/403), panne (5xx), délai dépassé (0). */
    public static class GeminiException extends RuntimeException {

        private final int status;

        public GeminiException(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
