package ma.labeco.catalog.admin;

import java.util.Objects;
import ma.labeco.common.core.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Refus de la gestion du catalogue en 4xx lisibles : le champ detail est
 * affiche tel quel dans l'editeur de la console.
 */
@RestControllerAdvice(assignableTypes = AdminCatalogController.class)
public class AdminErrorHandler {

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        HttpStatus status = switch (e.getCode()) {
            case "PRODUCT_NOT_FOUND", "BRAND_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "REF_TAKEN", "BRAND_TAKEN" -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return problem(status, e.getCode(), e.getMessage());
    }

    /** Premier champ invalide seulement : le formulaire signale deja les autres. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail invalid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse("La fiche est incomplète.");
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", detail);
    }

    /** Deux creations simultanees avec la meme reference : la base tranche. */
    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail duplicate(DuplicateKeyException e) {
        return problem(HttpStatus.CONFLICT, "REF_TAKEN", "Cette référence vient d'être créée au catalogue.");
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
