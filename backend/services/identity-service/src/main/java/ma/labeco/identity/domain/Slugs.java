package ma.labeco.identity.domain;

import java.text.Normalizer;
import java.util.Locale;

/** Identifiant lisible d'un laboratoire : « Laboratoire Al Madina » -> « laboratoire-al-madina ». */
public final class Slugs {

    private Slugs() {
    }

    public static String of(String text) {
        String ascii = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        String slug = ascii.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        return slug.isEmpty() ? "laboratoire" : slug;
    }
}
