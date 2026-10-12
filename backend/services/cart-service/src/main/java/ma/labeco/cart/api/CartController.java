package ma.labeco.cart.api;

import jakarta.validation.Valid;
import ma.labeco.cart.api.dto.CartDtos.CartView;
import ma.labeco.cart.api.dto.CartDtos.LineRequest;
import ma.labeco.cart.api.dto.CartDtos.ReplaceRequest;
import ma.labeco.cart.application.CartOwner;
import ma.labeco.cart.application.CartService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Panier courant de l'appelant : celui de son compte s'il est connecte, sinon
 * celui que designe l'en-tete X-Cart-Id.
 *
 * <p>La reference voyage dans le corps ou en parametre, jamais dans le chemin :
 * certaines references du catalogue contiennent des caracteres qu'un chemin
 * d'URL transporte mal.
 */
@RestController
@RequestMapping("/api/cart")
public class CartController {

    private final CartService carts;

    public CartController(CartService carts) {
        this.carts = carts;
    }

    @GetMapping
    public CartView get(@AuthenticationPrincipal Jwt jwt,
                        @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId) {
        return CartView.of(carts.get(CartOwner.resolve(jwt, cartId)));
    }

    /** Ajoute une quantite a la ligne, ou la cree. */
    @PostMapping("/lines")
    public CartView add(@AuthenticationPrincipal Jwt jwt,
                        @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId,
                        @Valid @RequestBody LineRequest line) {
        return CartView.of(carts.add(CartOwner.resolve(jwt, cartId), line.ref(), line.quantity()));
    }

    /** Fixe la quantite d'une ligne ; zero la retire. */
    @PutMapping("/lines")
    public CartView setQuantity(@AuthenticationPrincipal Jwt jwt,
                                @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId,
                                @Valid @RequestBody LineRequest line) {
        return CartView.of(carts.setQuantity(CartOwner.resolve(jwt, cartId), line.ref(), line.quantity()));
    }

    @DeleteMapping("/lines")
    public CartView remove(@AuthenticationPrincipal Jwt jwt,
                           @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId,
                           @RequestParam String ref) {
        return CartView.of(carts.remove(CartOwner.resolve(jwt, cartId), ref));
    }

    /** Remplace tout le panier. */
    @PutMapping
    public CartView replace(@AuthenticationPrincipal Jwt jwt,
                            @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId,
                            @Valid @RequestBody ReplaceRequest request) {
        return CartView.of(carts.replace(CartOwner.resolve(jwt, cartId), request.toLines()));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@AuthenticationPrincipal Jwt jwt,
                      @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId) {
        carts.clear(CartOwner.resolve(jwt, cartId));
    }

    /**
     * A la connexion : le panier invite (X-Cart-Id) rejoint celui du compte.
     * Reserve aux appels authentifies (voir SecurityConfig).
     */
    @PostMapping("/merge")
    public CartView merge(@AuthenticationPrincipal Jwt jwt,
                          @RequestHeader(value = CartOwner.CART_ID_HEADER, required = false) String cartId) {
        CartOwner guest = cartId == null || cartId.isBlank() ? null : CartOwner.guest(cartId);
        return CartView.of(carts.mergeGuest(CartOwner.user(jwt), guest));
    }
}
