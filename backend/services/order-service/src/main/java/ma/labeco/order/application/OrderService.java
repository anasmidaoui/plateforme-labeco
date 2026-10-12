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
import ma.labeco.order.api.dto.OrderDtos.Order;
import ma.labeco.order.application.port.CatalogPort.PricedVariant;
import ma.labeco.order.application.port.CatalogPort;
import ma.labeco.order.domain.LinePricing;
import ma.labeco.order.domain.OrderStatus;
import ma.labeco.order.domain.OrderTotals;
import ma.labeco.order.domain.OrderTotalsCalculator.OrderLineInput;
import ma.labeco.order.domain.OrderTotalsCalculator;
import ma.labeco.order.infrastructure.OrderRepository.NewLine;
import ma.labeco.order.infrastructure.OrderRepository.NewOrder;
import ma.labeco.order.infrastructure.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cas d'usage des commandes : passage en ligne et suivi par l'administration. */
@Service
public class OrderService {

    private static final BigDecimal VAT_RATE = new BigDecimal("0.20");
    private static final List<String> PAYMENT_METHODS =
            List.of("virement", "bon-de-commande", "carte", "compte-30j");

    private final OrderRepository orders;
    private final CatalogPort catalog;
    private final OrderTotalsCalculator calculator = OrderTotalsCalculator.moroccanDefault();

    public OrderService(OrderRepository orders, CatalogPort catalog) {
        this.orders = orders;
        this.catalog = catalog;
    }

    /** L'administration voit tout ; un client, les commandes de son laboratoire. */
    public List<Order> list(Caller caller) {
        return caller.admin() ? orders.findAll() : orders.findByOrganization(caller.organizationId());
    }

    /**
     * La commande d'un autre laboratoire repond « introuvable », pas « interdit » :
     * un client ne peut pas sonder quelles references existent.
     */
    public Order get(long id, Caller caller) {
        return (caller.admin() ? orders.findById(id) : orders.findByIdForOrganization(id, caller.organizationId()))
                .orElseThrow(() -> notFound(id));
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
                        .map(line -> new NewLine(line.ref(), line.name(), line.quantity(),
                                Money.mad(line.unitPrice()).amount(), VAT_RATE))
                        .toList()));
        return fetch(id);
    }

    /** Une ligne au prix verifie : base pour la remise de volume, unitaire apres palier. */
    private record PricedLine(String ref, String name, int quantity, BigDecimal basePrice, BigDecimal unitPrice) {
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
            lines.add(new PricedLine(line.ref(), variant.name(), line.quantity(), variant.price(), unit));
        }
        return lines;
    }

    private static String dirhams(BigDecimal amount) {
        return String.format(Locale.FRANCE, "%,.2f", amount);
    }

    /** Reserve a l'administration par SecurityConfig. */
    @Transactional
    public Order changeStatus(long id, String targetCode, String note) {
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
        if (!orders.updateStatus(id, current, target, note)) {
            throw new BusinessException("CONCURRENT_UPDATE",
                    "La commande a été modifiée entre-temps, la liste a été rechargée.");
        }
        return fetch(id);
    }

    private static BusinessException notFound(long id) {
        return new BusinessException("ORDER_NOT_FOUND", "Commande introuvable : " + id);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
