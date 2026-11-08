package ma.labeco.order.api;

import ma.labeco.common.core.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Traduit les refus metier en reponses lisibles, jamais en 500 : 4xx pour la
 * requete, 503 quand les prix ou le stock n'ont pas pu etre verifies.
 */
@RestControllerAdvice
public class ApiErrorHandler {

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        HttpStatus status = switch (e.getCode()) {
            case "ORDER_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "INVALID_TRANSITION", "CONCURRENT_UPDATE" -> HttpStatus.CONFLICT;
            case "SESSION_OUTDATED" -> HttpStatus.UNAUTHORIZED;
            case "PRICE_CHANGED", "OUT_OF_STOCK", "STOCK_TOO_LOW" -> HttpStatus.CONFLICT;
            case "PRICE_UNAVAILABLE", "CATALOG_UNAVAILABLE", "INVENTORY_UNAVAILABLE" ->
                    HttpStatus.SERVICE_UNAVAILABLE;
            case "NOT_A_CUSTOMER" -> HttpStatus.FORBIDDEN;
            default -> HttpStatus.BAD_REQUEST;
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
        problem.setProperty("code", e.getCode());
        return problem;
    }
}
