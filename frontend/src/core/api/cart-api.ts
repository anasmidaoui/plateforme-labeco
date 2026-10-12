import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, of } from 'rxjs';

/** Ligne telle que la conserve cart-service : une référence et sa quantité, sans prix. */
export interface ServerCartLine {
  ref: string;
  quantity: number;
}

export interface ServerCart {
  lines: ServerCartLine[];
  itemCount: number;
  updatedAt?: string | null;
}

/**
 * Frontière avec cart-service. Connecté, le panier est celui du compte (jeton
 * ajouté par l'intercepteur) ; sinon celui que désigne `cartId`, identifiant
 * tiré au hasard par ce navigateur.
 */
export abstract class CartApi {
  abstract get(cartId: string | null): Observable<ServerCart>;
  abstract add(cartId: string | null, ref: string, quantity: number): Observable<ServerCart>;
  /** Zéro retire la ligne. */
  abstract setQuantity(
    cartId: string | null,
    ref: string,
    quantity: number,
  ): Observable<ServerCart>;
  abstract replace(cartId: string | null, lines: ServerCartLine[]): Observable<ServerCart>;
  abstract clear(cartId: string | null): Observable<void>;
  /** À la connexion : le panier invité rejoint celui du compte, puis disparaît. */
  abstract merge(guestCartId: string): Observable<ServerCart>;
}

const CART_ID_HEADER = 'X-Cart-Id';

@Injectable()
export class HttpCartApi extends CartApi {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/cart';

  private headers(cartId: string | null): HttpHeaders {
    return cartId ? new HttpHeaders({ [CART_ID_HEADER]: cartId }) : new HttpHeaders();
  }

  get(cartId: string | null): Observable<ServerCart> {
    return this.http.get<ServerCart>(this.base, { headers: this.headers(cartId) });
  }

  add(cartId: string | null, ref: string, quantity: number): Observable<ServerCart> {
    return this.http.post<ServerCart>(
      `${this.base}/lines`,
      { ref, quantity },
      { headers: this.headers(cartId) },
    );
  }

  setQuantity(cartId: string | null, ref: string, quantity: number): Observable<ServerCart> {
    return this.http.put<ServerCart>(
      `${this.base}/lines`,
      { ref, quantity },
      { headers: this.headers(cartId) },
    );
  }

  replace(cartId: string | null, lines: ServerCartLine[]): Observable<ServerCart> {
    return this.http.put<ServerCart>(this.base, { lines }, { headers: this.headers(cartId) });
  }

  clear(cartId: string | null): Observable<void> {
    return this.http.delete<void>(this.base, { headers: this.headers(cartId) });
  }

  merge(guestCartId: string): Observable<ServerCart> {
    return this.http.post<ServerCart>(`${this.base}/merge`, null, {
      headers: this.headers(guestCartId),
    });
  }
}

/**
 * cart-service simulé en mémoire, mêmes règles que le serveur : quantités
 * cumulées à l'ajout, zéro qui retire, fusion qui additionne. Sert aux tests.
 */
@Injectable()
export class MockCartApi extends CartApi {
  /** Paniers par propriétaire : « guest:<id> », ou « user » pour le compte connecté. */
  readonly carts = new Map<string, ServerCartLine[]>();

  private key(cartId: string | null): string {
    return cartId ? `guest:${cartId}` : 'user';
  }

  private view(lines: ServerCartLine[]): ServerCart {
    return {
      lines: lines.map((line) => ({ ...line })),
      itemCount: lines.reduce((n, l) => n + l.quantity, 0),
    };
  }

  get(cartId: string | null): Observable<ServerCart> {
    return of(this.view(this.carts.get(this.key(cartId)) ?? []));
  }

  add(cartId: string | null, ref: string, quantity: number): Observable<ServerCart> {
    const lines = [...(this.carts.get(this.key(cartId)) ?? [])];
    const index = lines.findIndex((line) => line.ref === ref);
    if (index >= 0) {
      lines[index] = { ref, quantity: lines[index].quantity + quantity };
    } else {
      lines.push({ ref, quantity });
    }
    this.carts.set(this.key(cartId), lines);
    return of(this.view(lines));
  }

  setQuantity(cartId: string | null, ref: string, quantity: number): Observable<ServerCart> {
    const current = this.carts.get(this.key(cartId)) ?? [];
    const lines =
      quantity <= 0
        ? current.filter((line) => line.ref !== ref)
        : current.some((line) => line.ref === ref)
          ? current.map((line) => (line.ref === ref ? { ref, quantity } : line))
          : [...current, { ref, quantity }];
    this.carts.set(this.key(cartId), lines);
    return of(this.view(lines));
  }

  replace(cartId: string | null, lines: ServerCartLine[]): Observable<ServerCart> {
    this.carts.set(
      this.key(cartId),
      lines.map((line) => ({ ...line })),
    );
    return this.get(cartId);
  }

  clear(cartId: string | null): Observable<void> {
    this.carts.delete(this.key(cartId));
    return of(void 0);
  }

  merge(guestCartId: string): Observable<ServerCart> {
    const guest = this.carts.get(this.key(guestCartId)) ?? [];
    for (const line of guest) {
      this.add(null, line.ref, line.quantity).subscribe();
    }
    this.carts.delete(this.key(guestCartId));
    return this.get(null);
  }
}
