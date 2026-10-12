package ma.labeco.catalog.assistant;

import com.anthropic.errors.AnthropicServiceException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import ma.labeco.catalog.assistant.AssistantService.Answer;
import ma.labeco.catalog.assistant.AssistantService.Turn;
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
 * Assistant technique. Repond 503 {@code ASSISTANT_DISABLED} sans cle d'API :
 * le front bascule alors sur son assistant local.
 */
@RestController
@RequestMapping("/api/catalog/assistant")
public class AssistantController {

    private static final Logger log = LoggerFactory.getLogger(AssistantController.class);

    /** Historique borne : le contexte utile d'un echange de chat tient en quelques tours. */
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
        } catch (AnthropicServiceException e) {
            log.warn("Assistant : l'API Claude a repondu {} ({})", e.statusCode(), e.getMessage());
            return problem(HttpStatus.BAD_GATEWAY, "ASSISTANT_UPSTREAM",
                    "L'assistant est momentanément indisponible.");
        }
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }
}
