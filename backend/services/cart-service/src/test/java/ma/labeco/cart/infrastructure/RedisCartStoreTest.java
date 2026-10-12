package ma.labeco.cart.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Duration;
import java.time.Instant;
import ma.labeco.cart.application.CartOwner;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;
import org.junit.jupiter.api.Test;

/** Format stocke dans Redis, sans Redis : la serialisation seule. */
class RedisCartStoreTest {

    private final RedisCartStore store = new RedisCartStore(null,
            new ObjectMapper().registerModule(new JavaTimeModule()), Duration.ofDays(30), Duration.ofDays(90));

    @Test
    void unPanierRelitExactementCeQuiAEteEcrit() {
        Cart cart = Cart.empty()
                .add("112-4193", 2, Instant.parse("2026-10-09T08:00:00Z"))
                .add("CHEM-ACN-025", 1, Instant.parse("2026-10-09T08:05:00Z"));

        Cart reread = store.read(store.write(cart));

        assertThat(reread.lines()).containsExactly(new CartLine("112-4193", 2), new CartLine("CHEM-ACN-025", 1));
        assertThat(reread.updatedAt()).isEqualTo(Instant.parse("2026-10-09T08:05:00Z"));
    }

    @Test
    void unContenuAbsentOuIllisibleVautUnPanierVide() {
        assertThat(store.read(null).isEmpty()).isTrue();
        assertThat(store.read("{pas du json").isEmpty()).isTrue();
    }

    @Test
    void lesClesInviteEtCompteNeSeChevauchentPas() {
        assertThat(RedisCartStore.key(CartOwner.guest("3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b")))
                .isEqualTo("labeco:cart:guest:3f2b8c1e-9a4d-4e6f-8b7a-1c2d3e4f5a6b");
        assertThat(RedisCartStore.key(new CartOwner("user:42", false))).isEqualTo("labeco:cart:user:42");
    }
}
