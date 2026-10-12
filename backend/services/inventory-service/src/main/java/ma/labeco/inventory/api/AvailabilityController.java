package ma.labeco.inventory.api;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ma.labeco.inventory.domain.AvailabilityStatus;
import ma.labeco.inventory.infrastructure.StockRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Disponibilite demandee EN LOT, comme les tarifs. */
@RestController
@RequestMapping("/api/inventory")
public class AvailabilityController {

    private final StockRepository repo;

    public AvailabilityController(StockRepository repo) {
        this.repo = repo;
    }

    public record AvailabilityRequest(List<Long> variantIds) {
    }

    /** stockStatus prend l'une des quatre valeurs attendues par le front. */
    public record Availability(String stockStatus, int qtyAvailable, String leadTime) {
    }

    @PostMapping("/availability")
    public Map<Long, Availability> availability(@RequestBody AvailabilityRequest request) {
        if (request == null || request.variantIds() == null || request.variantIds().isEmpty()) {
            return Map.of();
        }
        Map<Long, Availability> result = new HashMap<>();
        for (Map<String, Object> row : repo.availability(request.variantIds())) {
            long id = ((Number) row.get("variant_id")).longValue();
            int qty = ((Number) row.get("qty_available")).intValue();
            int threshold = ((Number) row.get("threshold")).intValue();
            boolean hasEta = Boolean.TRUE.equals(row.get("has_eta"));
            String lead = (String) row.get("lead_time");

            String status = AvailabilityStatus.of(qty, threshold, hasEta);
            result.put(id, new Availability(status, Math.max(qty, 0), lead));
        }
        return result;
    }
}
