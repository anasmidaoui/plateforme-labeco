package ma.labeco.catalog.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import ma.labeco.catalog.admin.AdminDtos.AdminProduct;
import ma.labeco.catalog.admin.AdminDtos.FieldChange;

/**
 * Ce qui a changé sur une fiche, en mots lisibles par l'administration :
 * « Marque : VWR → Merck ». Une description longue est abrégée.
 */
final class ProductChanges {

    /** Au-delà, la description est abrégée dans l'historique (elle reste entière sur la fiche). */
    static final int MAX_TEXT = 160;

    private ProductChanges() {
    }

    static List<FieldChange> between(AdminProduct before, AdminProduct after) {
        List<FieldChange> changes = new ArrayList<>();
        if (before == null || after == null) {
            return changes;
        }
        add(changes, "Désignation", before.name(), after.name());
        add(changes, "Nom court", before.shortName(), after.shortName());
        add(changes, "Marque", before.brand(), after.brand());
        add(changes, "Catégorie", before.categoryName(), after.categoryName());
        add(changes, "N° CAS", before.cas(), after.cas());
        add(changes, "Formule", before.formula(), after.formula());
        add(changes, "Pureté", before.purity(), after.purity());
        if (!Objects.equals(clean(before.description()), clean(after.description()))) {
            changes.add(new FieldChange("Description", shorten(before.description()), shorten(after.description())));
        }
        add(changes, "Points forts", join(before.highlights(), " · "), join(after.highlights(), " · "));
        add(changes, "Mots-clés", join(before.keywords(), ", "), join(after.keywords(), ", "));
        add(changes, "Nouveauté", yesNo(before.isNew()), yesNo(after.isNew()));
        add(changes, "Promotion", yesNo(before.isPromo()), yesNo(after.isPromo()));
        return changes;
    }

    /** Ce que contenait la fiche à sa création, comme des champs passés de vide à rempli. */
    static List<FieldChange> creation(AdminProduct created, String ref, String packaging) {
        List<FieldChange> changes = new ArrayList<>();
        add(changes, "Désignation", null, created == null ? null : created.name());
        add(changes, "Référence", null, ref);
        add(changes, "Conditionnement", null, packaging);
        if (created != null) {
            add(changes, "Marque", null, created.brand());
            add(changes, "Catégorie", null, created.categoryName());
            add(changes, "N° CAS", null, created.cas());
        }
        return changes;
    }

    private static void add(List<FieldChange> changes, String field, String before, String after) {
        String from = clean(before);
        String to = clean(after);
        if (!Objects.equals(from, to)) {
            changes.add(new FieldChange(field, from, to));
        }
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String shorten(String value) {
        String text = clean(value);
        if (text == null) {
            return null;
        }
        String flat = text.replaceAll("\\s+", " ");
        return flat.length() <= MAX_TEXT ? flat : flat.substring(0, MAX_TEXT - 1).trim() + "…";
    }

    private static String join(List<String> values, String separator) {
        return values == null || values.isEmpty() ? null : String.join(separator, values);
    }

    private static String yesNo(boolean value) {
        return value ? "Oui" : "Non";
    }
}
