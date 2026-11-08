package ma.labeco.identity.application;

import java.util.List;
import ma.labeco.common.core.BusinessException;
import ma.labeco.identity.application.CurrentClient.Client;
import ma.labeco.identity.infrastructure.FavoriteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Favoris de l'utilisateur connecte : des references du catalogue, par identifiant de carte. */
@Service
public class FavoriteService {

    /** Une liste de favoris, pas une copie du catalogue. */
    static final int MAX_FAVORITES = 500;

    private final FavoriteRepository favorites;
    private final CurrentClient current;

    public FavoriteService(FavoriteRepository favorites, CurrentClient current) {
        this.favorites = favorites;
        this.current = current;
    }

    /** @return les identifiants de carte produit, derniers ajouts d'abord */
    public List<String> list(String subject) {
        Client client = current.of(subject);
        return favorites.variantIds(client.userId()).stream().map(String::valueOf).toList();
    }

    @Transactional
    public void add(String subject, long productId) {
        Client client = current.of(subject);
        long list = favorites.personalList(client.userId())
                .orElseGet(() -> favorites.createPersonalList(client.organizationId(), client.userId()));
        if (favorites.count(list) >= MAX_FAVORITES) {
            throw new BusinessException("TOO_MANY_FAVORITES",
                    "Vous avez déjà " + MAX_FAVORITES + " favoris : retirez-en avant d'en ajouter.");
        }
        favorites.add(list, productId);
    }

    @Transactional
    public void remove(String subject, long productId) {
        favorites.remove(current.of(subject).userId(), productId);
    }
}
