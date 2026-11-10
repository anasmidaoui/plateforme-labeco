package ma.labeco.catalog.review;

import java.util.Objects;
import ma.labeco.common.core.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Refus des avis en 4xx/5xx lisibles : le champ detail est affiché tel quel. */
@RestControllerAdvice(assignableTypes = {ReviewController.class, ReviewAdminController.class})
public class ReviewErrorHandler {

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        HttpStatus status = switch (e.getCode()) {
            case "PRODUCT_NOT_FOUND", "REVIEW_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "NOT_DELIVERED", "CLIENTS_ONLY" -> HttpStatus.FORBIDDEN;
            case "SESSION_OUTDATED" -> HttpStatus.UNAUTHORIZED;
            case "REVIEWS_UNAVAILABLE" -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_REQUEST;
        };
        return problem(status, e.getCode(), e.getMessage());
    }

    /** Premier champ invalide seulement : le formulaire signale déjà les autres. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail invalid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse("L'avis est incomplet.");
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", detail);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
