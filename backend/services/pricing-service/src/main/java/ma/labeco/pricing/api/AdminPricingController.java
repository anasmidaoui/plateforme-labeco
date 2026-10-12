package ma.labeco.pricing.api;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.List;
import ma.labeco.common.core.BusinessException;
import ma.labeco.pricing.api.PricingController.Price;
import ma.labeco.pricing.domain.PriceRules;
import ma.labeco.pricing.infrastructure.PriceAdminRepository;
import ma.labeco.pricing.infrastructure.PriceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Saisie des prix par la console d'administration (voir SecurityConfig). Le
 * bareme degressif s'applique ensuite de lui-meme au nouveau prix de base.
 */
@RestController
@RequestMapping("/api/pricing/admin")
public class AdminPricingController {

    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");

    private final PriceAdminRepository prices;
    private final PriceRepository catalog;

    public AdminPricingController(PriceAdminRepository prices, PriceRepository catalog) {
        this.prices = prices;
        this.catalog = catalog;
    }

    public record PriceUpdate(BigDecimal amountHt) {
    }

    /** Une ligne de l'historique, dates au calendrier marocain. */
    public record HistoryEntry(BigDecimal amountHt, String validFrom, String validTo) {
    }

    /** Nouveau prix HT de base d'une variante ; inchange, rien n'est ecrit. */
    @PutMapping("/prices/{variantId}")
    @Transactional
    public Price setPrice(@PathVariable long variantId, @RequestBody PriceUpdate update) {
        BigDecimal amount = PriceRules.amount(update == null ? null : update.amountHt());
        boolean unchanged = prices.currentPrice(variantId)
                .map(current -> current.compareTo(amount) == 0)
                .orElse(false);
        if (!unchanged) {
            prices.replaceCurrentPrice(variantId, amount);
        }
        return new Price(amount, PricingController.tiersFor(amount, catalog.defaultTiers()));
    }

    @GetMapping("/prices/{variantId}/history")
    public List<HistoryEntry> history(@PathVariable long variantId) {
        return prices.history(variantId).stream()
                .map(change -> new HistoryEntry(
                        change.amountHt(),
                        change.validFrom().atZoneSameInstant(MOROCCO).toLocalDate().toString(),
                        change.validTo() == null ? null
                                : change.validTo().atZoneSameInstant(MOROCCO).toLocalDate().toString()))
                .toList();
    }

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail refused(BusinessException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
