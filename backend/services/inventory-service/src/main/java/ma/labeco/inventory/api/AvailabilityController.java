package ma.labeco.inventory.api;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import ma.labeco.inventory.domain.AvailabilityStatus;
import ma.labeco.inventory.infrastructure.StockRepository;
import ma.labeco.inventory.infrastructure.SupplyRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Disponibilite demandee EN LOT, comme les tarifs. */
@RestController
@RequestMapping("/api/inventory")
public class AvailabilityController {

    private final StockRepository repo;
    private final SupplyRepository supply;

    public AvailabilityController(StockRepository repo, SupplyRepository supply) {
        this.repo = repo;
        this.supply = supply;
    }

    public record AvailabilityRequest(List<Long> variantIds) {
    }

    /**
     * stockStatus prend l'une des cinq valeurs attendues par le front ; pour
     * « average-delay », leadTime porte le délai moyen (« 5 j »).
     */
    public record Availability(String stockStatus, int qtyAvailable, String leadTime) {
    }

    /** Un dépôt qui a du stock disponible, ou un réapprovisionnement daté. */
    public record WarehouseAvailability(String code, String name, String city, int qtyAvailable,
                                        String leadTime, LocalDate restockEta) {
    }

    /**
     * Détail par dépôt, pour la fiche produit : « Disponible au dépôt de
     * Casablanca (12) ». Seuls les dépôts actifs qui ont du stock ou un
     * réapprovisionnement prévu y figurent.
     */
    @PostMapping("/availability/warehouses")
    public Map<Long, List<WarehouseAvailability>> warehouses(@RequestBody AvailabilityRequest request) {
        if (request == null || request.variantIds() == null || request.variantIds().isEmpty()) {
            return Map.of();
        }
        Map<Long, List<WarehouseAvailability>> result = new LinkedHashMap<>();
        for (Map<String, Object> row : repo.byWarehouse(request.variantIds())) {
            long id = ((Number) row.get("variant_id")).longValue();
            Object eta = row.get("restock_eta");
            result.computeIfAbsent(id, key -> new ArrayList<>()).add(new WarehouseAvailability(
                    (String) row.get("code"),
                    (String) row.get("name"),
                    (String) row.get("city"),
                    ((Number) row.get("qty_available")).intValue(),
                    (String) row.get("lead_time"),
                    eta instanceof java.sql.Date date ? date.toLocalDate() : (LocalDate) eta));
        }
        return result;
    }

    @PostMapping("/availability")
    public Map<Long, Availability> availability(@RequestBody AvailabilityRequest request) {
        if (request == null || request.variantIds() == null || request.variantIds().isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> delays = supply.averageDelays(request.variantIds());
        Map<Long, Availability> result = new HashMap<>();
        for (Map<String, Object> row : repo.availability(request.variantIds())) {
            long id = ((Number) row.get("variant_id")).longValue();
            int qty = ((Number) row.get("qty_available")).intValue();
            int threshold = ((Number) row.get("threshold")).intValue();
            boolean hasEta = Boolean.TRUE.equals(row.get("has_eta"));
            String lead = (String) row.get("lead_time");

            Integer delay = delays.get(id);
            String status = AvailabilityStatus.of(qty, threshold, hasEta, delay);
            result.put(id, new Availability(status, Math.max(qty, 0),
                    AvailabilityStatus.AVERAGE_DELAY.equals(status) ? AvailabilityStatus.averageDelayLabel(delay) : lead));
        }
        // Délai moyen sans aucune ligne de stock (pas encore de dépôt saisi) :
        // la référence se commande quand même.
        delays.forEach((id, days) -> result.putIfAbsent(id,
                new Availability(AvailabilityStatus.AVERAGE_DELAY, 0, AvailabilityStatus.averageDelayLabel(days))));
        return result;
    }
}
