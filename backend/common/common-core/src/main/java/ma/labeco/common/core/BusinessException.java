package ma.labeco.common.core;

/**
 * Violation d'une regle metier. Distincte des erreurs techniques : elle se
 * traduit par un 4xx et un message destine a l'utilisateur, jamais par un 500.
 */
public class BusinessException extends RuntimeException {

    private final String code;

    public BusinessException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
