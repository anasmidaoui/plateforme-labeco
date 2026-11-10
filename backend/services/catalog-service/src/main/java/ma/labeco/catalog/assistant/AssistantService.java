package ma.labeco.catalog.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import ma.labeco.catalog.api.dto.CatalogDtos.Page;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductCard;
import ma.labeco.catalog.api.dto.CatalogDtos.ProductDetail;
import ma.labeco.catalog.application.CatalogQueryService;
import ma.labeco.catalog.infrastructure.CatalogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Assistant technique adossé à Gemini, avec le catalogue comme seule source.
 *
 * <p>Boucle d'outils écrite à la main : le modèle demande une recherche
 * ({@code search_catalog}) ou une fiche ({@code get_product}), le service
 * l'exécute sur la vraie base et lui renvoie le résultat, jusqu'à la réponse
 * finale. On sait ainsi quels produits ont été montrés au modèle : ce sont
 * eux qui alimentent les vignettes et le bouton « Voir les résultats » du front.
 *
 * <p>Sans clé d'API ({@code GEMINI_API_KEY}), le service est désactivé et le
 * front retombe sur son assistant local.
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    /** Garde-fou contre une boucle d'outils qui ne se terminerait pas. */
    private static final int MAX_TOOL_ROUNDS = 4;
    private static final int MAX_QUERY_LENGTH = 120;

    /** Fins de réponse où Gemini a bloqué le contenu plutôt que de répondre. */
    private static final Set<String> BLOCKED = Set.of(
            "SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "RECITATION", "IMAGE_SAFETY");

    static final String REFUSAL = "Je ne peux pas répondre à cette demande. Nos ingénieurs peuvent "
            + "vous aider via une demande de devis.";

    private static final String SYSTEM_PROMPT = """
            Tu es l'assistant technique de LabEco Maroc, distributeur B2B de materiel et de \
            consommables de laboratoire. Tu reponds en francais, en trois a six phrases, a des \
            acheteurs et techniciens de laboratoire.

            Le catalogue est ta seule source pour les references, prix, disponibilites et \
            numeros CAS : utilise search_catalog avant de citer un produit, et get_product pour \
            les details d'une fiche. N'invente jamais une reference, un prix ou un delai. Si le \
            catalogue ne contient pas ce qu'il faut, dis-le et propose une demande de devis \
            (/devis) : les ingenieurs de LabEco sourcent les produits hors catalogue.

            Pour les questions de securite, rappelle que la fiche de donnees de securite du \
            fabricant fait foi. Les prix sont en dirhams hors taxes.""";

    private final CatalogQueryService catalog;
    private final ObjectMapper json;
    private final GeminiClient gemini;
    private final String thinkingLevel;

    public AssistantService(CatalogQueryService catalog, ObjectMapper json, GeminiClient gemini,
                            @Value("${labeco.assistant.thinking-level:}") String thinkingLevel) {
        this.catalog = catalog;
        this.json = json;
        this.gemini = gemini;
        this.thinkingLevel = thinkingLevel == null ? "" : thinkingLevel.trim();
        log.info(gemini.isConfigured()
                ? "Assistant IA actif : Gemini, modele {}"
                : "Assistant IA desactive : GEMINI_API_KEY absente, le front utilisera son assistant local",
                gemini.model());
    }

    public boolean isEnabled() {
        return gemini.isConfigured();
    }

    /** Tour de conversation déjà affiché dans le panneau, renvoyé pour le contexte. */
    public record Turn(String author, String text) {
    }

    /** Recherche que l'utilisateur peut ouvrir dans le catalogue, jamais lancée d'office. */
    public record SearchAction(String type, String q, boolean stockOnly, long total) {
    }

    public record Answer(String text, List<String> productSlugs, SearchAction action) {
    }

    public Answer ask(String question, List<Turn> history) {
        ArrayNode contents = json.createArrayNode();
        // Historique en alternance stricte user / model, en commençant par user.
        String expected = "user";
        for (Turn turn : history) {
            String role = "assistant".equals(turn.author()) ? "model" : "user";
            if (!role.equals(expected) || turn.text() == null || turn.text().isBlank()) {
                continue;
            }
            contents.add(textContent(role, turn.text()));
            expected = "user".equals(role) ? "model" : "user";
        }
        if ("model".equals(expected)) {
            // Le dernier tour retenu est une question sans réponse : on l'écarte
            // en repartant sans historique plutôt que d'envoyer deux « user ».
            return ask(question, List.of());
        }
        contents.add(textContent("user", question));

        ToolContext context = new ToolContext();
        for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
            JsonNode response = gemini.generate(request(contents));
            JsonNode candidate = response.path("candidates").path(0);
            if (response.path("promptFeedback").hasNonNull("blockReason") || candidate.isMissingNode()) {
                return new Answer(REFUSAL, List.of(), null);
            }
            JsonNode content = candidate.path("content");
            List<JsonNode> calls = new ArrayList<>();
            content.path("parts").forEach(part -> {
                if (part.has("functionCall")) {
                    calls.add(part.get("functionCall"));
                }
            });

            if (calls.isEmpty()) {
                String text = textOf(content);
                if (!text.isEmpty()) {
                    return new Answer(text, context.slugs(), context.action);
                }
                if (BLOCKED.contains(candidate.path("finishReason").asText())) {
                    return new Answer(REFUSAL, List.of(), null);
                }
                log.warn("Assistant : reponse vide de Gemini (fin : {})", candidate.path("finishReason").asText());
                return new Answer("Je n'ai pas pu formuler de réponse. Reformulez votre question "
                        + "ou ouvrez le catalogue.", context.slugs(), context.action);
            }

            // La réponse du modèle repart TELLE QUELLE : ses parties portent des
            // signatures de raisonnement que Gemini exige de retrouver au tour suivant.
            ObjectNode modelTurn = content.deepCopy();
            modelTurn.put("role", "model");
            contents.add(modelTurn);

            ObjectNode results = contents.addObject();
            results.put("role", "user");
            ArrayNode parts = results.putArray("parts");
            for (JsonNode call : calls) {
                ObjectNode functionResponse = parts.addObject().putObject("functionResponse");
                if (call.hasNonNull("id")) {
                    functionResponse.put("id", call.get("id").asText());
                }
                functionResponse.put("name", call.path("name").asText());
                functionResponse.set("response", runTool(call, context));
            }
        }
        log.warn("Assistant : plus de {} tours d'outils, reponse interrompue", MAX_TOOL_ROUNDS);
        return new Answer("Je n'ai pas pu terminer cette recherche. Reformulez votre question "
                + "ou ouvrez le catalogue.", context.slugs(), context.action);
    }

    private ObjectNode request(ArrayNode contents) {
        ObjectNode request = json.createObjectNode();
        request.putObject("systemInstruction").putArray("parts").addObject().put("text", SYSTEM_PROMPT);
        request.set("contents", contents);
        request.putArray("tools").addObject().set("functionDeclarations", toolDeclarations());
        ObjectNode generation = request.putObject("generationConfig");
        generation.put("maxOutputTokens", 4096);
        if (!thinkingLevel.isEmpty()) {
            generation.putObject("thinkingConfig").put("thinkingLevel", thinkingLevel);
        }
        return request;
    }

    private ObjectNode textContent(String role, String text) {
        ObjectNode content = json.createObjectNode();
        content.put("role", role);
        content.putArray("parts").addObject().put("text", text);
        return content;
    }

    /** Texte de la réponse, sans les éventuels résumés de raisonnement. */
    private static String textOf(JsonNode content) {
        List<String> texts = new ArrayList<>();
        content.path("parts").forEach(part -> {
            if (part.has("text") && !part.path("thought").asBoolean(false)) {
                texts.add(part.get("text").asText());
            }
        });
        return String.join("\n", texts).trim();
    }

    // --- Outils -------------------------------------------------------------

    /** Ce que les outils ont montré au modèle pendant cette requête. */
    private static final class ToolContext {
        private final Map<String, Boolean> slugs = new LinkedHashMap<>();
        private SearchAction action;

        List<String> slugs() {
            return slugs.keySet().stream().limit(4).collect(Collectors.toList());
        }
    }

    /** Résultat rendu au modèle ; une erreur aussi, pour qu'il puisse se corriger. */
    private ObjectNode runTool(JsonNode call, ToolContext context) {
        JsonNode args = call.path("args");
        try {
            Object result = switch (call.path("name").asText()) {
                case "search_catalog" -> searchCatalog(args, context);
                case "get_product" -> getProduct(args);
                default -> throw new IllegalArgumentException("Outil inconnu : " + call.path("name").asText());
            };
            return json.valueToTree(result);
        } catch (RuntimeException e) {
            ObjectNode error = json.createObjectNode();
            error.put("error", String.valueOf(e.getMessage()));
            return error;
        }
    }

    private Map<String, Object> searchCatalog(JsonNode args, ToolContext context) {
        String query = args.path("query").asText("").trim();
        if (query.length() < 2 || query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("la requete doit faire entre 2 et "
                    + MAX_QUERY_LENGTH + " caracteres");
        }
        boolean stockOnly = args.path("inStockOnly").asBoolean(false);
        Page<ProductCard> page = catalog.search(new CatalogRepository.Criteria(
                query, null, null, stockOnly, null, 0, 6));

        page.items().forEach(card -> context.slugs.putIfAbsent(card.slug(), true));
        context.action = new SearchAction("search", query, stockOnly, page.total());

        List<Map<String, Object>> items = page.items().stream().map(card -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("slug", card.slug());
            item.put("nom", card.name());
            item.put("reference", card.ref());
            item.put("marque", card.brand());
            item.put("cas", card.cas());
            item.put("conditionnement", card.packaging());
            item.put("prixHtDh", card.price());
            item.put("disponibilite", card.stockStatus());
            item.put("delai", card.leadTime());
            return item;
        }).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", page.total());
        result.put("produits", items);
        return result;
    }

    private Map<String, Object> getProduct(JsonNode args) {
        String slug = args.path("slug").asText("");
        if (slug.isBlank()) {
            throw new IllegalArgumentException("slug manquant");
        }
        ProductDetail detail = catalog.findBySlug(slug)
                .orElseThrow(() -> new IllegalArgumentException("produit introuvable : " + slug));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("nom", detail.name());
        item.put("marque", detail.brand());
        item.put("cas", detail.cas());
        item.put("formule", detail.formula());
        item.put("description", truncate(detail.description(), 1500));
        item.put("dangers", detail.hazards());
        item.put("certifications", detail.certifications());
        item.put("conditionnements", detail.variants().stream()
                .map(v -> Map.of("reference", String.valueOf(v.ref()),
                        "conditionnement", String.valueOf(v.packaging()),
                        "prixHtDh", String.valueOf(v.price()),
                        "disponibilite", String.valueOf(v.stockStatus())))
                .limit(8)
                .toList());
        return item;
    }

    /** Déclarations des deux outils, au format OpenAPI attendu par Gemini. */
    private ArrayNode toolDeclarations() {
        ArrayNode tools = json.createArrayNode();

        ObjectNode search = tools.addObject();
        search.put("name", "search_catalog");
        search.put("description", "Recherche des produits dans le catalogue LabEco par reference, "
                + "designation, marque ou numero CAS. Renvoie au plus 6 produits et le nombre total "
                + "de resultats.");
        ObjectNode searchParams = search.putObject("parameters");
        searchParams.put("type", "object");
        ObjectNode searchProps = searchParams.putObject("properties");
        searchProps.putObject("query").put("type", "string")
                .put("description", "Mots-cles, reference ou numero CAS");
        searchProps.putObject("inStockOnly").put("type", "boolean")
                .put("description", "Ne garder que les produits disponibles");
        searchParams.putArray("required").add("query");

        ObjectNode product = tools.addObject();
        product.put("name", "get_product");
        product.put("description", "Fiche detaillee d'un produit du catalogue : description, mentions "
                + "de danger, certifications et conditionnements avec prix.");
        ObjectNode productParams = product.putObject("parameters");
        productParams.put("type", "object");
        productParams.putObject("properties").putObject("slug").put("type", "string")
                .put("description", "Slug renvoye par search_catalog");
        productParams.putArray("required").add("slug");

        return tools;
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
