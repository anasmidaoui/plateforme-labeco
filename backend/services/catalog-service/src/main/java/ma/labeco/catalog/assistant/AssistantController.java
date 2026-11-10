package ma.labeco.catalog.assistant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import ma.labeco.catalog.assistant.AssistantService.Answer;
import ma.labeco.catalog.assistant.AssistantService.Turn;
import ma.labeco.catalog.assistant.GeminiClient.GeminiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Assistant technique, réservé aux comptes connectés (401 sinon, voir
 * SecurityConfig). Répond 503 {@code ASSISTANT_DISABLED} sans clé d'API,
 * 502 {@code ASSISTANT_UPSTREAM} si Gemini échoue : dans les deux cas le front
 * bascule sur son assistant local.
 */
@RestController
@RequestMapping("/api/catalog/assistant")
public class AssistantController {

    private static final Logger log = LoggerFactory.getLogger(AssistantController.class);

    /** Historique borné : le contexte utile d'un échange de chat tient en quelques tours. */
    private static final int MAX_HISTORY = 8;

    private final AssistantService assistant;

    public AssistantController(AssistantService assistant) {
        this.assistant = assistant;
    }

    public record Question(@NotBlank @Size(max = 1000) String question, List<Turn> history) {
    }

    @PostMapping
    public ResponseEntity<?> ask(@Valid @RequestBody Question body) {
        if (!assistant.isEnabled()) {
            return problem(HttpStatus.SERVICE_UNAVAILABLE, "ASSISTANT_DISABLED",
                    "Assistant IA non configuré sur ce serveur.");
        }
        List<Turn> history = body.history() == null ? List.of()
                : body.history().subList(Math.max(0, body.history().size() - MAX_HISTORY), body.history().size());
        try {
            Answer answer = assistant.ask(body.question().trim(), history);
            return ResponseEntity.ok(answer);
        } catch (GeminiException e) {
            // Corps de l'erreur Google dans le journal (jamais la clé, qui est dans un en-tête).
            log.warn("Assistant : l'API Gemini a repondu {} ({})", e.status(), e.getMessage());
            return problem(HttpStatus.BAD_GATEWAY, "ASSISTANT_UPSTREAM", e.status() == 429
                    ? "L'assistant est très sollicité : réessayez dans une minute."
                    : "L'assistant est momentanément indisponible.");
        }
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }
}
