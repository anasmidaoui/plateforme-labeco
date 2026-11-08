package ma.labeco.quote.api;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.common.security.Caller;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteRequest;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteUpdate;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteView;
import ma.labeco.quote.application.QuoteService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Devis : demander est ouvert a tous (avec ou sans compte), lire exige un
 * jeton, traiter est reserve a l'administration (voir SecurityConfig).
 */
@RestController
@RequestMapping("/api/quotes")
public class QuoteController {

    private final QuoteService quotes;

    public QuoteController(QuoteService quotes) {
        this.quotes = quotes;
    }

    /** Un client connecte rattache la demande a son laboratoire : il la retrouve dans son espace. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public QuoteView submit(@Valid @RequestBody QuoteRequest request, @AuthenticationPrincipal Jwt jwt) {
        return quotes.submit(request, jwt == null ? null : Caller.from(jwt));
    }

    @GetMapping
    public List<QuoteView> list(@AuthenticationPrincipal Jwt jwt) {
        return quotes.list(Caller.from(jwt));
    }

    @PatchMapping("/{id}")
    public QuoteView update(@PathVariable long id, @Valid @RequestBody QuoteUpdate change) {
        return quotes.update(id, change);
    }
}
