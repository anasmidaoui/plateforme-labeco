package ma.labeco.order.api;

import jakarta.validation.Valid;
import java.util.List;
import ma.labeco.common.security.Actor;
import ma.labeco.common.security.Caller;
import ma.labeco.order.api.dto.OrderDtos.BillingData;
import ma.labeco.order.api.dto.OrderDtos.CreateOrder;
import ma.labeco.order.api.dto.OrderDtos.Order;
import ma.labeco.order.api.dto.OrderDtos.OrderHistory;
import ma.labeco.order.api.dto.OrderDtos.StatusChange;
import ma.labeco.order.application.OrderService;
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
 * API des commandes, reservee aux comptes connectes (voir SecurityConfig).
 * Le laboratoire du client vient du jeton, jamais du corps de la requete.
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public List<Order> list(@AuthenticationPrincipal Jwt jwt) {
        return orders.list(Caller.from(jwt));
    }

    /**
     * Parmi les references demandées, celles que le laboratoire du client a
     * reçues (commande livrée). catalog-service s'en sert, avec le jeton du
     * client, avant d'accepter un avis.
     */
    @PostMapping("/delivered-refs")
    public List<String> deliveredRefs(@RequestBody RefsRequest request, @AuthenticationPrincipal Jwt jwt) {
        return orders.deliveredRefs(Caller.from(jwt), request == null ? List.of() : request.refs());
    }

    /** En POST, comme les tarifs : les références voyagent dans le corps, sans souci d'encodage. */
    public record RefsRequest(List<String> refs) {
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        return orders.get(id, Caller.from(jwt));
    }

    /** Extrait recopie sur la facture par billing-service (administration seulement). */
    @GetMapping("/{id}/billing")
    public BillingData billing(@PathVariable long id) {
        return orders.billingData(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Order place(@Valid @RequestBody CreateOrder request, @AuthenticationPrincipal Jwt jwt) {
        return orders.place(request, Caller.from(jwt), Actor.of(jwt));
    }

    @PatchMapping("/{id}/status")
    public Order changeStatus(@PathVariable long id, @Valid @RequestBody StatusChange change,
                              @AuthenticationPrincipal Jwt jwt) {
        return orders.changeStatus(id, change.status(), change.note(), Actor.of(jwt));
    }

    /** Dossier et étapes datées, avec leur auteur (administration seulement, voir SecurityConfig). */
    @GetMapping("/{id}/history")
    public OrderHistory history(@PathVariable long id) {
        return orders.history(id);
    }
}
