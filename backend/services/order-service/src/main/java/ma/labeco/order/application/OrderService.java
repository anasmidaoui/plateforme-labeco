package ma.labeco.order.application;

import java.math.BigDecimal;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import ma.labeco.common.core.BusinessException;
import ma.labeco.common.core.Money;
import ma.labeco.common.security.Caller;
import ma.labeco.order.api.dto.OrderDtos.BillingData;
import ma.labeco.order.api.dto.OrderDtos.CreateOrder;
import ma.labeco.order.api.dto.OrderDtos.CreateOrderLine;
import ma.labeco.order.api.dto.OrderDtos.OrderFile;
import ma.labeco.order.api.dto.OrderDtos.OrderHistory;
import ma.labeco.order.api.dto.OrderDtos.Order;
import ma.labeco.order.application.port.CatalogPort.PricedVariant;
import ma.labeco.order.application.port.CatalogPort;
import ma.labeco.order.application.port.InventoryPort.ShortStock;
import ma.labeco.order.application.port.InventoryPort.StockLine;
import ma.labeco.order.application.port.InventoryPort;
import ma.labeco.order.domain.LinePricing;
import ma.labeco.order.domain.OrderStatus;
import ma.labeco.order.domain.OrderTotals;
import ma.labeco.order.domain.OrderTotalsCalculator.OrderLineInput;
import ma.labeco.order.domain.OrderTotalsCalculator;
import ma.labeco.order.infrastructure.OrderRepository.NewLine;
import ma.labeco.order.infrastructure.OrderRepository.NewOrder;
import ma.labeco.order.infrastructure.OrderRepository.StockedLine;
import ma.labeco.order.infrastructure.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Cas d'usage des commandes : passage en ligne et suivi par l'administration. */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private static final BigDecimal VAT_RATE = new BigDecimal("0.20");
    private static final List<String> PAYMENT_METHODS =
            List.of("virement", "bon-de-commande", "carte", "compte-30j");

    private final OrderRepository orders;
    private final CatalogPort catalog;
    private final InventoryPort inventory;
    private final OrderTotalsCalculator calculator = OrderTotalsCalculator.moroccanDefault();

    public OrderService(OrderRepository orders, CatalogPort catalog, InventoryPort inventory) {
        this.orders = orders;
        this.catalog = catalog;
        this.inventory = inventory;
    }

    /** L'administration voit tout ; un client, les commandes de son laboratoire. */
    public List<Order> list(Caller caller) {
        return caller.admin() ? orders.findAll() : orders.findByOrganization(caller.organizationId());
    }

    /** Une commande compte au plus 200 lignes : autant de references au plus. */
    private static final int MAX_REFS = 200;

    /**
     * References reçues par le laboratoire du client (commandes livrées), parmi
     * celles demandées. Un administrateur n'a pas de laboratoire : liste vide.
     */
    public List<String> deliveredRefs(Caller caller, List<String> refs) {
        if (caller.admin() || refs == null || refs.isEmpty()) {
            return List.of();
        }
        List<String> wanted = refs.stream()
                .filter(ref -> ref != null && !ref.isBlank())
                .map(String::trim)
                .distinct()
                .limit(MAX_REFS)
                .toList();
        return orders.deliveredRefs(caller.organizationId(), wanted);
    }

    /**
     * La commande d'un autre laboratoire repond « introuvable », pas « interdit » :
     * un client ne peut pas sonder quelles references existent.
     */
    public Order get(long id, Caller caller) {
        return (caller.admin() ? orders.findById(id) : orders.findByIdForOrganization(id, caller.organizationId()))
                .orElseThrow(() -> notFound(id));
    }

    /** Dossier et étapes d'une commande (page Historique de la console, administration seulement). */
    public OrderHistory history(long id) {
        OrderFile file = orders.file(id).orElseThrow(() -> notFound(id));
        return new OrderHistory(file, orders.history(id));
    }

        /** Reserve a l'administration par SecurityConfig : billing-service l'appelle avec le jeton de l'admin. */
    public BillingData billingData(long id) {
        return orders.billingData(id).orElseThrow(() -> notFound(id));
    }

    private Order fetch(long id) {
        return orders.findById(id).orElseThrow(() -> notFound(id));
    }

    /**
     * Enregistre une commande. Prix et totaux sont ceux du serveur, jamais
     * ceux du navigateur : chaque ligne est revérifiée auprès du catalogue.
     */
    @Transactional
    public Order place(CreateOrder request, Caller caller) {
        return place(request, caller, null);
    }

    /** @param actor e-mail du client, première étape de l'historique de la commande */
    @Transactional
    public Order place(CreateOrder request, Caller caller, String actor) {
        // SecurityConfig n'ouvre deja POST qu'aux clients ; on ne le suppose pas ici.
        if (caller.admin()) {
            throw new BusinessException("NOT_A_CUSTOMER",
                    "Un compte administrateur ne passe pas de commande : connectez-vous avec un compte client.");
        }
        if (!PAYMENT_METHODS.contains(request.paymentMethod())) {
            throw new BusinessException("INVALID_PAYMENT_METHOD",
                    "Mode de paiement inconnu : " + request.paymentMethod());
        }

        List<PricedLine> lines = price(request.lines());
        OrderTotals totals = calculator.compute(lines.stream()
                .map(line -> new OrderLineInput(line.ref(), line.quantity(),
                        Money.mad(line.basePrice()), Money.mad(line.unitPrice())))
                .toList());

        long id = orders.insert(new NewOrder(
                caller.organizationId(),
                orders.nextReference(Year.now().getValue()),
                request.paymentMethod(),
                blankToNull(request.purchaseOrderNumber()),
                request.deliveryContact(),
                blankToNull(request.deliveryPhone()),
                request.deliveryAddress(),
                request.deliveryCity(),
                blankToNull(request.deliveryPostalCode()),
                blankToNull(request.deliveryNotes()),
                request.billingCompany(),
                blankToNull(request.billingIce()),
                request.billingAddress(),
                request.billingCity(),
                totals,
                lines.stream()
                        .map(line -> new NewLine(line.variantId(), line.ref(), line.name(), line.quantity(),
                                Money.mad(line.unitPrice()).amount(), VAT_RATE))
                        .toList(),
                actor));
        reserveStock(id, lines);
        return fetch(id);
    }

    /**
     * Reserve le stock de la commande, tout ou rien. Si la commande n'est
     * finalement pas enregistree (stock refuse, base indisponible…), ce qui a
     * ete reserve est rendu.
     */
    private void reserveStock(long orderId, List<PricedLine> lines) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        releaseQuietly(orderId);
                    }
                }
            });
        }
        try {
            inventory.reserve(orderId, lines.stream()
                    .map(line -> new StockLine(line.variantId(), line.quantity()))
                    .toList());
        } catch (ShortStock e) {
            throw new BusinessException("OUT_OF_STOCK",
                    "Stock insuffisant pour « %s » : %s, vous en demandez %d. Ajustez la quantité dans votre panier."
                            .formatted(nameOf(e.variantId(), lines), availableText(e.available()), e.requested()));
        }
    }

    private void releaseQuietly(long orderId) {
        try {
            inventory.release(orderId);
        } catch (RuntimeException e) {
            log.warn("Commande {} non enregistree : son stock reserve n'a pas pu etre rendu ({})",
                    orderId, e.getMessage());
        }
    }

    private static String nameOf(long variantId, List<PricedLine> lines) {
        return lines.stream()
                .filter(line -> line.variantId() == variantId)
                .map(PricedLine::name)
                .findFirst()
                .orElse("un article");
    }

    private static String availableText(int available) {
        return available == 0 ? "plus aucun en stock" : available + " disponible(s)";
    }

    /** Une ligne au prix verifie : base pour la remise de volume, unitaire apres palier. */
    private record PricedLine(long variantId, String ref, String name, int quantity, BigDecimal basePrice,
                              BigDecimal unitPrice) {
    }

    /**
     * Prix de chaque ligne d'apres le catalogue, en un seul appel.
     *
     * <p>Un prix affiche different du prix verifie refuse la commande au lieu
     * de la corriger en silence : le client ne paie jamais un autre prix que
     * celui qu'il a vu, et un prix modifie dans le navigateur ne passe pas.
     */
    private List<PricedLine> price(List<CreateOrderLine> requested) {
        Map<String, PricedVariant> catalogue = catalog
                .pricedVariants(requested.stream().map(CreateOrderLine::ref).distinct().toList())
                .stream()
                .collect(Collectors.toMap(PricedVariant::ref, Function.identity(), (first, second) -> first));

        List<PricedLine> lines = new ArrayList<>(requested.size());
        for (CreateOrderLine line : requested) {
            PricedVariant variant = catalogue.get(line.ref());
            if (variant == null) {
                throw new BusinessException("UNKNOWN_REFERENCE",
                        "La référence %s n'est plus au catalogue : retirez-la du panier.".formatted(line.ref()));
            }
            if (variant.price() == null) {
                throw new BusinessException("PRICE_UNAVAILABLE",
                        "Le tarif de « %s » est momentanément indisponible : la commande n'a pas été enregistrée."
                                .formatted(variant.name()));
            }
            BigDecimal unit = LinePricing.unitPrice(variant.price(), variant.priceTiers(), line.quantity());
            if (!LinePricing.samePrice(line.unitPrice(), unit)) {
                throw new BusinessException("PRICE_CHANGED",
                        "Le prix de « %s » est de %s DH HT, et non %s : rechargez la page pour mettre votre panier à jour."
                                .formatted(variant.name(), dirhams(unit), dirhams(line.unitPrice())));
            }
            lines.add(new PricedLine(Long.parseLong(variant.variantId()), line.ref(), variant.name(),
                    line.quantity(), variant.price(), unit));
        }
        return lines;
    }

    private static String dirhams(BigDecimal amount) {
        return String.format(Locale.FRANCE, "%,.2f", amount);
    }

    /** Reserve a l'administration par SecurityConfig. */
    @Transactional
    public Order changeStatus(long id, String targetCode, String note) {
        return changeStatus(id, targetCode, note, null);
    }

    /** @param actor e-mail de l'administrateur, inscrit à l'historique de la commande */
    @Transactional
    public Order changeStatus(long id, String targetCode, String note, String actor) {
        OrderStatus target = OrderStatus.fromCode(targetCode).orElseThrow(() ->
                new BusinessException("INVALID_STATUS", "Statut inconnu : " + targetCode));
        OrderStatus current = orders.statusOf(id).orElseThrow(() -> notFound(id));

        if (current == target) {
            // Cas typique : un autre administrateur vient de faire la meme action.
            throw new BusinessException("CONCURRENT_UPDATE",
                    "La commande est déjà « %s », la liste a été rechargée.".formatted(current.label()));
        }
        if (!current.canTransitionTo(target)) {
            throw new BusinessException("INVALID_TRANSITION",
                    "Passage de « %s » à « %s » non autorisé.".formatted(current.label(), target.label()));
        }
        if (!orders.updateStatus(id, current, target, note, actor)) {
            throw new BusinessException("CONCURRENT_UPDATE",
                    "La commande a été modifiée entre-temps, la liste a été rechargée.");
        }
        // Apres le changement de statut : s'il echoue, le stock n'est pas touche.
        // Si le stock refuse, l'exception annule le changement de statut.
        if (target == OrderStatus.EXPEDIEE) {
            shipStock(id);
        } else if (target == OrderStatus.ANNULEE) {
            // Apres expedition, il n'y a plus rien de reserve : le stock parti ne revient
            // pas tout seul, l'administration le ressaisit si la marchandise est retournee.
            inventory.release(id);
        }
        return fetch(id);
    }

    /** La marchandise quitte le depot : retiree du stock physique. */
    private void shipStock(long id) {
        List<StockedLine> lines = withVariants(orders.stockedLines(id));
        List<StockLine> stock = lines.stream()
                .filter(line -> line.variantId() != null)
                .map(line -> new StockLine(line.variantId(), line.quantity()))
                .toList();
        if (stock.isEmpty()) {
            return;
        }
        try {
            inventory.ship(id, stock);
        } catch (ShortStock e) {
            String name = lines.stream()
                    .filter(line -> line.variantId() != null && line.variantId() == e.variantId())
                    .map(StockedLine::name)
                    .findFirst()
                    .orElse("un article");
            throw new BusinessException("STOCK_TOO_LOW",
                    ("Impossible d'expédier : il manque %d « %s » en stock (%s). "
                            + "Mettez le stock à jour dans Produits & Stocks, puis réessayez.")
                            .formatted(e.requested() - e.available(), name, availableText(e.available())));
        }
    }

    /**
     * Commandes passees avant l'enregistrement de la variante sur chaque ligne :
     * elle est retrouvee par la reference. Une reference retiree du catalogue
     * depuis n'a plus de stock a retirer.
     */
    private List<StockedLine> withVariants(List<StockedLine> lines) {
        List<String> unknown = lines.stream()
                .filter(line -> line.variantId() == null)
                .map(StockedLine::ref)
                .distinct()
                .toList();
        if (unknown.isEmpty()) {
            return lines;
        }
        Map<String, Long> byRef = catalog.pricedVariants(unknown).stream()
                .filter(variant -> variant.variantId() != null)
                .collect(Collectors.toMap(PricedVariant::ref, variant -> Long.parseLong(variant.variantId()),
                        (first, second) -> first));
        return lines.stream()
                .map(line -> line.variantId() != null ? line
                        : new StockedLine(line.ref(), line.name(), byRef.get(line.ref()), line.quantity()))
                .toList();
    }

    private static BusinessException notFound(long id) {
        return new BusinessException("ORDER_NOT_FOUND", "Commande introuvable : " + id);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
