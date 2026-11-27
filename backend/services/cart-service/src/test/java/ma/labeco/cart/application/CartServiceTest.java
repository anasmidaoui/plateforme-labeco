package ma.labeco.cart.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import ma.labeco.cart.application.port.CartStore;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;
import ma.labeco.common.core.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class CartServiceTest {

    private static final String GUEST_ID = "3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b";

    /** Stockage en memoire : meme contrat que Redis, sans Redis. */
    static final class InMemoryCartStore implements CartStore {
        final Map<String, Cart> carts = new HashMap<>();

        @Override
        public Cart load(CartOwner owner) {
            return carts.getOrDefault(owner.key(), Cart.empty());
        }

        @Override
        public Cart update(CartOwner owner, UnaryOperator<Cart> change) {
            Cart next = change.apply(load(owner));
            if (next.isEmpty()) {
                carts.remove(owner.key());
            } else {
                carts.put(owner.key(), next);
            }
            return next;
        }

        @Override
        public void delete(CartOwner owner) {
            carts.remove(owner.key());
        }
    }

    private InMemoryCartStore store;
    private CartService service;
    private CartOwner user;
    private CartOwner guest;

    @BeforeEach
    void setUp() {
        store = new InMemoryCartStore();
        service = new CartService(store, Clock.fixed(Instant.parse("2026-10-09T08:00:00Z"), ZoneOffset.UTC));
        user = CartOwner.user(Jwt.withTokenValue("t").header("alg", "RS256").subject("user-42").build());
        guest = CartOwner.guest(GUEST_ID);
    }

    @Test
    void sansIdentifiantLePanierEstVideEtNePeutPasEtreModifie() {
        assertThat(service.get(null).isEmpty()).isTrue();
        assertThatThrownBy(() -> service.add(null, "A", 1))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Panier non identifié");
    }

    @Test
    void unPanierInviteEstConserveEntreDeuxAppels() {
        service.add(guest, "A", 2);
        service.add(guest, "B", 1);

        assertThat(service.get(CartOwner.guest(GUEST_ID)).lines())
                .containsExactly(new CartLine("A", 2), new CartLine("B", 1));
    }

    @Test
    void aLaConnexionLePanierInviteRejointCeluiDuCompteEtDisparait() {
        service.add(user, "A", 1);
        service.add(guest, "A", 2);
        service.add(guest, "B", 1);

        Cart merged = service.mergeGuest(user, guest);

        assertThat(merged.lines()).containsExactly(new CartLine("A", 3), new CartLine("B", 1));
        assertThat(service.get(guest).isEmpty()).isTrue();
        // Rejouer la fusion (nouvel essai reseau) ne double pas les quantites.
        assertThat(service.mergeGuest(user, guest).lines())
                .containsExactly(new CartLine("A", 3), new CartLine("B", 1));
    }

    @Test
    void remplacerReprendUnPanierTenuParLeNavigateur() {
        service.add(guest, "ANCIEN", 1);
        Cart cart = service.replace(guest, List.of(new CartLine("A", 2), new CartLine("B", 5)));

        assertThat(cart.lines()).containsExactly(new CartLine("A", 2), new CartLine("B", 5));
    }

    @Test
    void viderSupprimeLePanier() {
        service.add(user, "A", 1);
        service.clear(user);
        assertThat(store.carts).isEmpty();
    }

    @Test
    void unRefusMetierNeModifieRien() {
        service.add(user, "A", 1);
        assertThatThrownBy(() -> service.setQuantity(user, "A", -3)).isInstanceOf(BusinessException.class);
        assertThat(service.get(user).lines()).containsExactly(new CartLine("A", 1));
    }
}
