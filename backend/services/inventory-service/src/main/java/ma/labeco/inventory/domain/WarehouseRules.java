package ma.labeco.inventory.domain;

import java.util.Locale;
import java.util.regex.Pattern;
import ma.labeco.common.core.BusinessException;

/** Regles de saisie d'un depot : code court et stable, nom et ville lisibles. */
public final class WarehouseRules {

    /** Le code sert de cle a la saisie du stock : court, sans espace ni accent. */
    private static final Pattern CODE = Pattern.compile("^[A-Z0-9-]{2,12}$");

    private WarehouseRules() {
    }

    /** « casa-1 » devient « CASA-1 ». */
    public static String code(String raw) {
        String code = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(code).matches()) {
            throw new BusinessException("INVALID_WAREHOUSE",
                    "Code de dépôt invalide : 2 à 12 lettres, chiffres ou tirets, par exemple « CASA » ou « RBT-2 ».");
        }
        return code;
    }

    public static String name(String raw) {
        return text(raw, 80, "Donnez un nom au dépôt, par exemple « Dépôt central Casablanca ».", "Nom du dépôt");
    }

    public static String city(String raw) {
        return text(raw, 60, "Indiquez la ville du dépôt.", "Ville");
    }

    private static String text(String raw, int max, String missing, String field) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw new BusinessException("INVALID_WAREHOUSE", missing);
        }
        if (value.length() > max) {
            throw new BusinessException("INVALID_WAREHOUSE", field + " trop long : " + max + " caractères au plus.");
        }
        return value;
    }
}
