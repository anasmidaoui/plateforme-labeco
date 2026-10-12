package ma.labeco.cart.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.UnaryOperator;
import ma.labeco.cart.application.CartOwner;
import ma.labeco.cart.application.port.CartStore;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;
import ma.labeco.common.core.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Un panier = une cle Redis contenant son JSON, avec une duree de vie
 * relancee a chaque modification.
 *
 * <p>Les modifications passent par WATCH / MULTI / EXEC : si une autre requete
 * ecrit le meme panier entre la lecture et l'ecriture, Redis annule la
 * transaction et la modification est rejouee sur la version a jour. Deux ajouts
 * simultanes (deux onglets) s'additionnent donc au lieu de s'ecraser.
 */
@Component
public class RedisCartStore implements CartStore {

    private static final Logger log = LoggerFactory.getLogger(RedisCartStore.class);

    static final String PREFIX = "labeco:cart:";
    private static final int MAX_ATTEMPTS = 5;

    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final Duration guestTtl;
    private final Duration userTtl;

    /** Forme stockee, distincte du domaine : le format Redis ne bouge pas si Cart evolue. */
    record StoredCart(List<CartLine> lines, Instant updatedAt) {
    }

    public RedisCartStore(StringRedisTemplate redis, ObjectMapper json,
                          @Value("${labeco.cart.guest-ttl}") Duration guestTtl,
                          @Value("${labeco.cart.user-ttl}") Duration userTtl) {
        this.redis = redis;
        this.json = json;
        this.guestTtl = guestTtl;
        this.userTtl = userTtl;
    }

    @Override
    public Cart load(CartOwner owner) {
        try {
            return read(redis.opsForValue().get(key(owner)));
        } catch (DataAccessException e) {
            throw unavailable(e);
        }
    }

    @Override
    public Cart update(CartOwner owner, UnaryOperator<Cart> change) {
        String key = key(owner);
        try {
            for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
                Cart[] written = new Cart[1];
                List<Object> result = redis.execute(new SessionCallback<>() {
                    @Override
                    @SuppressWarnings({"unchecked", "rawtypes"})
                    public List<Object> execute(RedisOperations operations) {
                        operations.watch(key);
                        Cart next;
                        try {
                            next = change.apply(read((String) operations.opsForValue().get(key)));
                        } catch (RuntimeException e) {
                            // Refus metier (quantite, panier plein) : rien n'est ecrit.
                            operations.unwatch();
                            throw e;
                        }
                        written[0] = next;
                        operations.multi();
                        if (next.isEmpty()) {
                            operations.delete(key);
                        } else {
                            operations.opsForValue().set(key, write(next), ttl(owner));
                        }
                        return operations.exec();
                    }
                });
                // Transaction annulee par WATCH : resultat vide, on rejoue.
                if (result != null && !result.isEmpty()) {
                    return written[0];
                }
            }
        } catch (DataAccessException e) {
            throw unavailable(e);
        }
        throw new BusinessException("CART_BUSY",
                "Le panier est modifié ailleurs au même moment : réessayez dans un instant.");
    }

    @Override
    public void delete(CartOwner owner) {
        try {
            redis.delete(key(owner));
        } catch (DataAccessException e) {
            throw unavailable(e);
        }
    }

    static String key(CartOwner owner) {
        return PREFIX + owner.key();
    }

    private Duration ttl(CartOwner owner) {
        return owner.guest() ? guestTtl : userTtl;
    }

    /** Un contenu illisible (format d'une ancienne version) vaut un panier vide, pas une erreur 500. */
    Cart read(String raw) {
        if (raw == null || raw.isBlank()) {
            return Cart.empty();
        }
        try {
            StoredCart stored = json.readValue(raw, StoredCart.class);
            return new Cart(stored.lines() == null ? List.of() : stored.lines(), stored.updatedAt());
        } catch (JsonProcessingException | RuntimeException e) {
            log.warn("Panier illisible, remplace par un panier vide : {}", e.getMessage());
            return Cart.empty();
        }
    }

    String write(Cart cart) {
        try {
            return json.writeValueAsString(new StoredCart(cart.lines(), cart.updatedAt()));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Panier impossible a serialiser", e);
        }
    }

    private static BusinessException unavailable(DataAccessException e) {
        log.warn("Redis injoignable : {}", e.getMessage());
        return new BusinessException("CART_UNAVAILABLE",
                "Le panier est momentanément indisponible : vos articles restent enregistrés sur cet appareil.");
    }
}
