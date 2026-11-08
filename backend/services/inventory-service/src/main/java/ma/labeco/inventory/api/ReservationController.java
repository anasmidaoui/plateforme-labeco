package ma.labeco.inventory.api;

import java.util.List;
import ma.labeco.common.core.BusinessException;
import ma.labeco.inventory.application.ReservationService;
import ma.labeco.inventory.application.ReservationService.StockLine;
import ma.labeco.inventory.domain.InsufficientStock;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stock des commandes, appelé par order-service seulement : jeton de service
 * exigé (voir SecurityConfig), et route non relayée par nginx.
 */
@RestController
@RequestMapping("/api/inventory/internal/orders/{orderId}")
public class ReservationController {

    private final ReservationService reservations;

    public ReservationController(ReservationService reservations) {
        this.reservations = reservations;
    }

    public record StockLines(List<StockLine> lines) {
    }

    /** Commande passée. */
    @PutMapping("/reservation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reserve(@PathVariable long orderId, @RequestBody StockLines body) {
        reservations.reserve(orderId, body == null ? null : body.lines());
    }

    /** Commande annulée. */
    @DeleteMapping("/reservation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@PathVariable long orderId) {
        reservations.release(orderId);
    }

    /** Commande expédiée. */
    @PostMapping("/shipment")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void ship(@PathVariable long orderId, @RequestBody StockLines body) {
        reservations.ship(orderId, body == null ? null : body.lines());
    }

    /** 409 avec le détail chiffré : order-service en fait un message avec le nom du produit. */
    @ExceptionHandler(InsufficientStock.class)
    public ProblemDetail insufficient(InsufficientStock e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setProperty("code", e.getCode());
        problem.setProperty("variantId", e.variantId());
        problem.setProperty("available", e.available());
        problem.setProperty("requested", e.requested());
        return problem;
    }

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail refused(BusinessException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
