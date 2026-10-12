package ma.labeco.catalog.application;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Preparation d'une saisie utilisateur pour la recherche SQL.
 *
 * <p>Tout ce qui part vers PostgreSQL est reduit a des lettres et des chiffres
 * (requete plein texte) ou echappe (motifs LIKE) : la saisie ne peut ni casser
 * la syntaxe de {@code to_tsquery}, ni injecter de joker.
 */
public final class SearchText {

    private SearchText() {
    }

    /**
     * Requete plein texte par prefixe : « gants nitr » donne
     * {@code gants:* & nitr:*}, qui trouve « Gants en nitrile » pendant la
     * frappe. Chaine vide si la saisie ne contient aucun mot.
     */
    public static String prefixQuery(String raw) {
        if (raw == null) {
            return "";
        }
        return Arrays.stream(raw.split("[^\\p{L}\\p{N}]+"))
                .filter(word -> !word.isBlank())
                .map(word -> word + ":*")
                .collect(Collectors.joining(" & "));
    }

    /** Minuscules sans accents, comme {@code unaccent(lower(...))} cote SQL. */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return Normalizer.normalize(raw.trim().toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
    }

    /** Echappe les jokers LIKE ; a utiliser avec {@code ESCAPE '\'}. */
    public static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
