package ma.labeco.identity.api;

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
 * Traduit les refus en 4xx lisibles. Le champ detail est affiche tel quel par
 * le front : il est donc redige pour l'utilisateur, en francais.
 */
@RestControllerAdvice
public class ApiErrorHandler {

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail business(BusinessException e) {
        HttpStatus status = switch (e.getCode()) {
            case "EMAIL_TAKEN", "ICE_TAKEN" -> HttpStatus.CONFLICT;
            case "INVALID_CREDENTIALS", "SESSION_EXPIRED", "MFA_INVALID", "MFA_CHALLENGE_INVALID",
                 "REAUTH_FAILED" -> HttpStatus.UNAUTHORIZED;
            case "ACCOUNT_LOCKED", "MFA_LOCKED" -> HttpStatus.LOCKED;
            case "SELF_RESET_FORBIDDEN" -> HttpStatus.FORBIDDEN;
            case "ADMIN_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "MFA_SETUP_EXPIRED", "MFA_NOT_PENDING" -> HttpStatus.CONFLICT;
            case "ACCOUNT_DISABLED", "WRONG_SPACE", "CLIENT_ONLY" -> HttpStatus.FORBIDDEN;
            case "TOO_MANY_MESSAGES" -> HttpStatus.TOO_MANY_REQUESTS;
            case "MESSAGE_NOT_FOUND", "CLIENT_NOT_FOUND", "SITE_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "MAIN_SITE" -> HttpStatus.CONFLICT;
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

    /** Deux inscriptions simultanees avec le meme e-mail ou le meme ICE : la base tranche. */
    @ExceptionHandler(DuplicateKeyException.class)
    public ProblemDetail duplicate(DuplicateKeyException e) {
        return problem(HttpStatus.CONFLICT, "ALREADY_EXISTS",
                "Un compte existe déjà avec ces informations (e-mail ou ICE).");
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
