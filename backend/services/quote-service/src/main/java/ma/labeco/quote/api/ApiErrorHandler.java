package ma.labeco.quote.api;

import java.util.Objects;
import ma.labeco.common.core.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Refus en ProblemDetail ; detail est redige pour l'utilisateur, le front l'affiche tel quel. */
@RestControllerAdvice
public class ApiErrorHandler {

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        HttpStatus status = switch (e.getCode()) {
            case "QUOTE_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "TOO_MANY_QUOTES" -> HttpStatus.TOO_MANY_REQUESTS;
            case "SESSION_OUTDATED" -> HttpStatus.UNAUTHORIZED;
            default -> HttpStatus.BAD_REQUEST;
        };
        return problem(status, e.getCode(), e.getMessage());
    }

    /** Premier champ invalide seulement : le formulaire du front signale deja les autres. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail invalid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse("Le formulaire est incomplet.");
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", detail);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
