package ma.labeco.identity.domain;

import java.util.Locale;
import ma.labeco.common.core.BusinessException;

/**
 * Site depuis lequel on se connecte. La boutique et la console sont deux sites
 * distincts (deux adresses) : un jeton d'administrateur ne doit jamais etre
 * stocke par la boutique, ou une faille sur une page publique suffirait a le
 * voler. Chaque site n'ouvre donc de session qu'au role qui lui revient.
 */
public enum LoginSpace {
    BOUTIQUE("client"),
    CONSOLE("admin");

    private final String role;

    LoginSpace(String role) {
        this.role = role;
    }

    /** Sans precision, c'est la boutique : les clients existants n'envoient rien. */
    public static LoginSpace of(String code) {
        if (code == null || code.isBlank()) {
            return BOUTIQUE;
        }
        return switch (code.trim().toLowerCase(Locale.ROOT)) {
            case "boutique" -> BOUTIQUE;
            case "console" -> CONSOLE;
            default -> throw new BusinessException("INVALID_SPACE", "Site de connexion inconnu : " + code);
        };
    }

    /**
     * Verifie apres le mot de passe : avant, la reponse dirait a un inconnu
     * qu'une adresse appartient a un administrateur.
     */
    public void requireRole(String accountRole) {
        if (role.equals(accountRole)) {
            return;
        }
        throw new BusinessException("WRONG_SPACE", this == BOUTIQUE
                ? "Ce compte d'administration se connecte sur la console LabEco, pas sur la boutique."
                : "La console est réservée au personnel LabEco. Connectez-vous sur la boutique.");
    }
}
