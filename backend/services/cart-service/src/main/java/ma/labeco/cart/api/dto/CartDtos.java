package ma.labeco.cart.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import ma.labeco.cart.domain.Cart;
import ma.labeco.cart.domain.CartLine;

/**
 * Contrats du panier. Les lignes ont la forme que le front gardait deja dans
 * localStorage ({@code { ref, quantity }}) : le passage au serveur ne change
 * rien a sa facon de reconstruire les lignes depuis le catalogue.
 */
public final class CartDtos {

    private CartDtos() {
    }

    public record CartView(List<LineView> lines, int itemCount, Instant updatedAt) {

        public static CartView of(Cart cart) {
            return new CartView(
                    cart.lines().stream().map(line -> new LineView(line.ref(), line.quantity())).toList(),
                    cart.itemCount(),
                    cart.updatedAt());
        }
    }

    public record LineView(String ref, int quantity) {
    }

    /**
     * Ajout ({@code POST}) ou quantite fixee ({@code PUT}, zero retire la ligne).
     * Les bornes de quantite sont verifiees par le domaine, avec un message lisible.
     */
    public record LineRequest(@NotBlank String ref, @NotNull Integer quantity) {
    }

    /** Remplacement complet, pour reprendre un panier tenu par le navigateur. */
    public record ReplaceRequest(@NotNull List<@Valid LineRequest> lines) {

        public List<CartLine> toLines() {
            return lines.stream().map(line -> new CartLine(line.ref(), line.quantity())).toList();
        }
    }
}
