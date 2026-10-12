package ma.labeco.catalog.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import ma.labeco.catalog.application.port.InventoryPort;
import ma.labeco.catalog.application.port.PricingPort;
import ma.labeco.catalog.infrastructure.CatalogRepository;
import ma.labeco.catalog.infrastructure.CatalogRepository.Offer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Tient a jour la copie locale des prix et du stock (table variant_offer).
 *
 * <p>Synchronisation periodique plutot qu'evenements : pricing-service et
 * inventory-service n'ont aujourd'hui aucune API d'ecriture — leurs donnees
 * changent par import SQL — et ne publieraient donc aucun evenement. Le jour
 * ou ils en emettront ({@code PriceChanged}, {@code StockChanged}), un
 * consommateur RabbitMQ appellera {@link CatalogRepository#upsertOffers} et ce
 * job deviendra un simple filet de securite.
 *
 * <p>Si un service ne repond pas, les ports renvoient une carte vide : on
 * n'ecrase alors rien plutot que de marquer tout le catalogue en rupture.
 */
@Component
public class OfferSynchronizer {

    private static final Logger log = LoggerFactory.getLogger(OfferSynchronizer.class);

    /** Meme ordre de grandeur qu'une grosse page : un lot par appel HTTP. */
    private static final int BATCH = 500;

    private final CatalogRepository repo;
    private final PricingPort pricing;
    private final InventoryPort inventory;

    public OfferSynchronizer(CatalogRepository repo, PricingPort pricing, InventoryPort inventory) {
        this.repo = repo;
        this.pricing = pricing;
        this.inventory = inventory;
    }

    @Scheduled(initialDelayString = "${labeco.offers.initial-delay:PT5S}",
               fixedDelayString = "${labeco.offers.refresh-every:PT10M}")
    public void synchronize() {
        List<Long> ids = repo.defaultVariantIds();
        int written = 0;
        int skipped = 0;
        for (int from = 0; from < ids.size(); from += BATCH) {
            List<Long> batch = ids.subList(from, Math.min(from + BATCH, ids.size()));
            Map<Long, PricingPort.Price> prices = pricing.pricesFor(batch);
            Map<Long, InventoryPort.Availability> stock = inventory.availabilityFor(batch);
            if (prices.isEmpty() && stock.isEmpty()) {
                skipped += batch.size();
                continue;
            }
            List<Offer> offers = new ArrayList<>(batch.size());
            for (Long id : batch) {
                PricingPort.Price price = prices.get(id);
                InventoryPort.Availability av = stock.getOrDefault(id, InventoryPort.Availability.unknown());
                offers.add(new Offer(id, price == null ? null : price.amountHt(),
                        av.stockStatus(), av.qtyAvailable()));
            }
            repo.upsertOffers(offers);
            written += offers.size();
        }
        if (skipped > 0) {
            log.warn("Offres : {} ecrites, {} ignorees faute de reponse de pricing/inventory", written, skipped);
        } else {
            log.info("Offres synchronisees : {}", written);
        }
    }
}
