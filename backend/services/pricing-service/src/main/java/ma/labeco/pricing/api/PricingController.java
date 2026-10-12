package ma.labeco.pricing.api;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ma.labeco.pricing.infrastructure.PriceRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tarifs demandes EN LOT.
 *
 * <p>Deliberement en POST : la liste d'identifiants d'une page de catalogue
 * depasse vite la longueur raisonnable d'une URL.
 */
@RestController
@RequestMapping("/api/pricing")
public class PricingController {

    private final PriceRepository repo;

    public PricingController(PriceRepository repo) {
        this.repo = repo;
    }

    public record PriceRequest(List<Long> variantIds) {
    }

    public record Tier(int minQty, BigDecimal unitPrice) {
    }

    public record Price(BigDecimal amountHt, List<Tier> tiers) {
    }

    @PostMapping("/prices")
    public Map<Long, Price> prices(@RequestBody PriceRequest request) {
        if (request == null || request.variantIds() == null || request.variantIds().isEmpty()) {
            return Map.of();
        }
        List<Map<String, Object>> tierRows = repo.defaultTiers();

        Map<Long, Price> result = new HashMap<>();
        for (Map<String, Object> row : repo.currentPrices(request.variantIds())) {
            long id = ((Number) row.get("variant_id")).longValue();
            BigDecimal base = PriceRepository.decimal(row.get("amount_ht"));
            result.put(id, new Price(base, tiersFor(base, tierRows)));
        }
        return result;
    }

    /** Applique chaque palier au prix de base : c'est ce que la fiche produit affiche. */
    static List<Tier> tiersFor(BigDecimal base, List<Map<String, Object>> rows) {
        return rows.stream().map(t -> {
            BigDecimal pct = PriceRepository.decimal(t.get("discount_pct"));
            BigDecimal factor = BigDecimal.ONE.subtract(
                    pct.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
            return new Tier(((Number) t.get("min_qty")).intValue(),
                    base.multiply(factor).setScale(2, RoundingMode.HALF_UP));
        }).toList();
    }
}
