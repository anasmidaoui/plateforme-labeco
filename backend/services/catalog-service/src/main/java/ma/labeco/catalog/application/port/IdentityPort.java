package ma.labeco.catalog.application.port;

import java.util.Optional;

/** Profil du client, lu dans identity-service avec SON jeton. */
public interface IdentityPort {

    /** Ce qu'un avis montre de son auteur : jamais le nom du laboratoire. */
    record LabProfile(String laboratoryType, String city) {
    }

    /** Vide si identity-service ne répond pas : l'avis garde alors une signature générique. */
    Optional<LabProfile> profile(String bearerToken);
}
