package ma.labeco.catalog.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import ma.labeco.common.core.BusinessException;

/**
 * Regles de saisie d'une fiche produit par l'administration. Fonctions pures :
 * sans base ni HTTP.
 */
public final class ProductRules {

    /** Numero CAS : 2 a 7 chiffres, 2 chiffres, 1 chiffre de controle. */
    private static final Pattern CAS = Pattern.compile("^(\\d{2,7})-(\\d{2})-(\\d)$");

    private ProductRules() {
    }

    /** Texte facultatif : espaces retires, vide ramene a null. */
    public static String optional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * Numero CAS verifie, chiffre de controle compris : une faute de frappe sur
     * un CAS fait chercher la mauvaise molecule — et la recherche du catalogue
     * s'appuie dessus.
     */
    public static String cas(String value) {
        String cas = optional(value);
        if (cas == null) {
            return null;
        }
        var match = CAS.matcher(cas);
        if (!match.matches()) {
            throw new BusinessException("INVALID_CAS",
                    "Numéro CAS invalide : « %s ». Format attendu : 64-17-5.".formatted(cas));
        }
        String digits = match.group(1) + match.group(2);
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            // Le chiffre le plus a droite compte 1 fois, le suivant 2 fois, etc.
            sum += (digits.length() - i) * (digits.charAt(i) - '0');
        }
        if (sum % 10 != match.group(3).charAt(0) - '0') {
            throw new BusinessException("INVALID_CAS",
                    "Numéro CAS invalide : « %s » (chiffre de contrôle incorrect).".formatted(cas));
        }
        return cas;
    }

    /**
     * Liste saisie ligne a ligne (points forts, mots-cles) : espaces retires,
     * lignes vides et doublons ecartes, ordre de saisie conserve.
     */
    public static List<String> cleanList(List<String> values, int max, String label) {
        if (values == null) {
            return List.of();
        }
        Map<String, String> unique = new LinkedHashMap<>();
        for (String value : values) {
            String clean = optional(value);
            if (clean != null) {
                unique.putIfAbsent(clean.toLowerCase(Locale.ROOT), clean);
            }
        }
        if (unique.size() > max) {
            throw new BusinessException("TOO_MANY_ITEMS",
                    "%s : %d au plus.".formatted(label, max));
        }
        return new ArrayList<>(unique.values());
    }

    /** « Acétonitrile HPLC 2,5 L » -> « acetonitrile-hplc-2-5-l ». */
    public static String slugOf(String name) {
        String ascii = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (slug.length() > 80) {
            slug = slug.substring(0, 80).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "produit" : slug;
    }
}
