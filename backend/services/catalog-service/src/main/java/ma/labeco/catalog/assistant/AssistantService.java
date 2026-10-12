package ma.labeco.catalog.assistant;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.BetaTextBlock;
import com.anthropic.models.beta.messages.BetaTool;
import com.anthropic.models.beta.messages.BetaToolResultBlockParam;
import com.anthropic.models.beta.messages.BetaToolUseBlock;
import com.anthropic.models.beta.messages.MessageCreateParams;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Assistant technique adosse a Claude, avec le catalogue comme seule source.
 *
 * <p>Boucle d'outils ecrite a la main plutot que via le Tool Runner du SDK :
 * celui-ci instancie lui-meme les outils, ce qui interdit d'y injecter
 * {@link CatalogQueryService} et de savoir, requete par requete, quels produits
 * ont ete montres au modele — or c'est ce qui alimente les vignettes et le
 * bouton « Voir les resultats » du front.
 *
 * <p>Sans cle d'API ({@code ANTHROPIC_API_KEY}), le service est desactive et le
 * front retombe sur son assistant local.
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    /** Garde-fou contre une boucle d'outils qui ne se terminerait pas. */
    private static final int MAX_TOOL_ROUNDS = 4;
    private static final int MAX_QUERY_LENGTH = 120;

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
    private final String model;
    private final AnthropicClient client;

    public AssistantService(CatalogQueryService catalog, ObjectMapper json,
                            @Value("${labeco.assistant.model}") String model,
                            @Value("${labeco.assistant.api-key:}") String apiKey) {
        this.catalog = catalog;
        this.json = json;
        this.model = model;
        this.client = apiKey.isBlank() ? null : AnthropicOkHttpClient.builder()
                .apiKey(apiKey)
                .timeout(Duration.ofSeconds(60))
                .build();
        log.info(client == null
                ? "Assistant IA desactive : ANTHROPIC_API_KEY absente, le front utilisera son assistant local"
                : "Assistant IA actif, modele {}", model);
    }

    public boolean isEnabled() {
        return client != null;
    }

    /** Tour de conversation deja affiche dans le panneau, renvoye pour le contexte. */
    public record Turn(String author, String text) {
    }

    /** Recherche que l'utilisateur peut ouvrir dans le catalogue, jamais lancee d'office. */
    public record SearchAction(String type, String q, boolean stockOnly, long total) {
    }

    public record Answer(String text, List<String> productSlugs, SearchAction action) {
    }

    public Answer ask(String question, List<Turn> history) {
        MessageCreateParams.Builder params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(4096L)
                .system(SYSTEM_PROMPT)
                .addTool(searchTool())
                .addTool(productTool())
                // Effort bas : une reponse de chat courte, pas un raisonnement long.
                .putAdditionalBodyProperty("output_config", JsonValue.from(Map.of("effort", "low")))
                // Si un filtre de securite refuse la demande, l'API bascule
                // d'elle-meme sur un autre modele plutot que de repondre vide.
                .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));

        // Historique en alternance stricte user / assistant, en commencant par user.
        String expected = "user";
        for (Turn turn : history) {
            String role = "assistant".equals(turn.author()) ? "assistant" : "user";
            if (!role.equals(expected) || turn.text() == null || turn.text().isBlank()) {
                continue;
            }
            if ("user".equals(role)) {
                params.addUserMessage(turn.text());
            } else {
                params.addAssistantMessage(turn.text());
            }
            expected = "user".equals(role) ? "assistant" : "user";
        }
        if ("assistant".equals(expected)) {
            // Le dernier tour retenu est une question sans reponse : on l'ecarte
            // en repartant sans historique plutot que d'envoyer deux « user ».
            return ask(question, List.of());
        }
        params.addUserMessage(question);

        ToolContext context = new ToolContext();
        for (int round = 0; round <= MAX_TOOL_ROUNDS; round++) {
            BetaMessage response = client.beta().messages().create(params.build());
            BetaStopReason stop = response.stopReason().orElse(null);

            if (BetaStopReason.REFUSAL.equals(stop)) {
                return new Answer("Je ne peux pas répondre à cette demande. Nos ingénieurs peuvent "
                        + "vous aider via une demande de devis.", List.of(), null);
            }
            List<BetaToolUseBlock> calls = response.content().stream()
                    .flatMap(block -> block.toolUse().stream())
                    .toList();
            if (!BetaStopReason.TOOL_USE.equals(stop) || calls.isEmpty()) {
                return new Answer(textOf(response), context.slugs(), context.action);
            }

            params.addMessage(response);
            List<BetaContentBlockParam> results = new ArrayList<>(calls.size());
            for (BetaToolUseBlock call : calls) {
                results.add(BetaContentBlockParam.ofToolResult(runTool(call, context)));
            }
            params.addUserMessageOfBetaContentBlockParams(results);
        }
        log.warn("Assistant : plus de {} tours d'outils, reponse interrompue", MAX_TOOL_ROUNDS);
        return new Answer("Je n'ai pas pu terminer cette recherche. Reformulez votre question "
                + "ou ouvrez le catalogue.", context.slugs(), context.action);
    }

    // --- Outils -------------------------------------------------------------

    /** Ce que les outils ont montre au modele pendant cette requete. */
    private static final class ToolContext {
        private final Map<String, Boolean> slugs = new LinkedHashMap<>();
        private SearchAction action;

        List<String> slugs() {
            return slugs.keySet().stream().limit(4).collect(Collectors.toList());
        }
    }

    /** Entrees des outils ; lues par {@link BetaToolUseBlock#input(Class)}. */
    public record SearchInput(String query, Boolean inStockOnly) {
    }

    public record ProductInput(String slug) {
    }

    private BetaToolResultBlockParam runTool(BetaToolUseBlock call, ToolContext context) {
        try {
            String content = switch (call.name()) {
                case "search_catalog" -> searchCatalog(call.input(SearchInput.class), context);
                case "get_product" -> getProduct(call.input(ProductInput.class));
                default -> throw new IllegalArgumentException("Outil inconnu : " + call.name());
            };
            return BetaToolResultBlockParam.builder().toolUseId(call.id()).content(content).build();
        } catch (RuntimeException e) {
            // Une erreur d'outil est rendue au modele, qui peut se corriger.
            return BetaToolResultBlockParam.builder()
                    .toolUseId(call.id())
                    .content("Erreur : " + e.getMessage())
                    .isError(true)
                    .build();
        }
    }

    private String searchCatalog(SearchInput input, ToolContext context) {
        String query = input == null || input.query() == null ? "" : input.query().trim();
        if (query.length() < 2 || query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("la requete doit faire entre 2 et "
                    + MAX_QUERY_LENGTH + " caracteres");
        }
        boolean stockOnly = Boolean.TRUE.equals(input.inStockOnly());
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
        return write(Map.of("total", page.total(), "produits", items));
    }

    private String getProduct(ProductInput input) {
        if (input == null || input.slug() == null) {
            throw new IllegalArgumentException("slug manquant");
        }
        ProductDetail detail = catalog.findBySlug(input.slug())
                .orElseThrow(() -> new IllegalArgumentException("produit introuvable : " + input.slug()));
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
        return write(item);
    }

    private static BetaTool searchTool() {
        return BetaTool.builder()
                .name("search_catalog")
                .description("Recherche des produits dans le catalogue LabEco par reference, "
                        + "designation, marque ou numero CAS. Renvoie au plus 6 produits et le "
                        + "nombre total de resultats.")
                .inputSchema(BetaTool.InputSchema.builder()
                        .properties(BetaTool.InputSchema.Properties.builder()
                                .putAdditionalProperty("query", JsonValue.from(Map.of(
                                        "type", "string",
                                        "description", "Mots-cles, reference ou numero CAS")))
                                .putAdditionalProperty("inStockOnly", JsonValue.from(Map.of(
                                        "type", "boolean",
                                        "description", "Ne garder que les produits disponibles")))
                                .build())
                        .required(List.of("query"))
                        .build())
                .build();
    }

    private static BetaTool productTool() {
        return BetaTool.builder()
                .name("get_product")
                .description("Fiche detaillee d'un produit du catalogue : description, mentions "
                        + "de danger, certifications et conditionnements avec prix.")
                .inputSchema(BetaTool.InputSchema.builder()
                        .properties(BetaTool.InputSchema.Properties.builder()
                                .putAdditionalProperty("slug", JsonValue.from(Map.of(
                                        "type", "string",
                                        "description", "Slug renvoye par search_catalog")))
                                .build())
                        .required(List.of("slug"))
                        .build())
                .build();
    }

    private static String textOf(BetaMessage message) {
        return message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(BetaTextBlock::text)
                .collect(Collectors.joining("\n"))
                .trim();
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String text, int max) {
        return text == null || text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
