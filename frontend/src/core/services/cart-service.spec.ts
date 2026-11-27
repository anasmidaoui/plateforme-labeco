import { TestBed } from '@angular/core/testing';
import { Observable, throwError } from 'rxjs';

import { AuthApi } from '../api/auth-api';
import { MockAuthApi } from '../api/auth-api.mock';
import { CartApi, MockCartApi, ServerCart } from '../api/cart-api';
import { CatalogApi, MockCatalogApi } from '../api/catalog-api';
import { Product } from '../models/catalog';
import { AuthService } from './auth-service';
import { CartService, FREE_SHIPPING_THRESHOLD, SHIPPING_FEE, VAT_RATE } from './cart-service';
import { CatalogService } from './catalog-service';

describe('CartService', () => {
  let cart: CartService;
  let catalog: CatalogService;
  let server: MockCartApi;

  const product = (ref: string): Product => {
    const found = catalog.productByRef(ref);
    if (!found) {
      throw new Error(`Produit absent du catalogue de test : ${ref}`);
    }
    return found;
  };

  const setUp = (api: CartApi = new MockCartApi()) => {
    TestBed.configureTestingModule({
      providers: [
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: AuthApi, useClass: MockAuthApi },
        { provide: CartApi, useValue: api },
      ],
    });
    catalog = TestBed.inject(CatalogService);
    cart = TestBed.inject(CartService);
  };

  beforeEach(() => localStorage.clear());

  describe('calculs', () => {
    beforeEach(() => {
      setUp();
      cart.clear();
    });

    it('ajoute une ligne et cumule les quantités de la même référence', () => {
      const item = product('CHEM-ACN-025');
      cart.add(item);
      cart.add(item, 2);

      expect(cart.lines().length).toBe(1);
      expect(cart.count()).toBe(3);
    });

    it('applique le palier dégressif dès que la quantité atteint le seuil', () => {
      const item = product('CHEM-ACN-025');
      cart.add(item, 4);
      expect(cart.lines()[0].unitPrice).toBe(item.price);

      cart.setQuantity(item.id, 5);
      const tier = item.priceTiers.find((candidate) => candidate.minQty === 5);
      expect(cart.lines()[0].unitPrice).toBe(tier!.unitPrice);
      expect(cart.lines()[0].unitPrice).toBeLessThan(item.price);
    });

    it('retire la ligne quand la quantité tombe à zéro', () => {
      const item = product('EPI-GLV-100B');
      cart.add(item, 2);
      cart.setQuantity(item.id, 0);

      expect(cart.lines().length).toBe(0);
      expect(cart.count()).toBe(0);
    });

    it('ignore une quantité illisible (champ vidé) au lieu de casser la ligne', () => {
      const item = product('EPI-GLV-100B');
      cart.add(item, 2);
      cart.setQuantity(item.id, Number.NaN);

      expect(cart.lines()[0].quantity).toBe(2);
    });

    it('facture le transport sous le franco de port et l’offre au-delà', () => {
      const cheap = product('EPI-GLV-100B'); // 85 DH
      cart.add(cheap, 2);
      expect(cart.totals().subtotalHt).toBeLessThan(FREE_SHIPPING_THRESHOLD);
      expect(cart.totals().shipping).toBe(SHIPPING_FEE);

      cart.clear();
      cart.add(product('NL-CENT-4R-2025'));
      expect(cart.totals().subtotalHt).toBeGreaterThan(FREE_SHIPPING_THRESHOLD);
      expect(cart.totals().shipping).toBe(0);
    });

    it('calcule la TVA et le total TTC sur le sous-total transport inclus', () => {
      const item = product('EPI-GLV-100B');
      cart.add(item, 2);

      const { subtotalHt, shipping, vat, totalTtc } = cart.totals();
      expect(vat).toBeCloseTo((subtotalHt + shipping) * VAT_RATE, 2);
      expect(totalTtc).toBeCloseTo(subtotalHt + shipping + vat, 2);
    });

    it('chiffre la remise volume obtenue par rapport au tarif unitaire de base', () => {
      const item = product('CHEM-ACN-025');
      cart.add(item, 10);

      const expected = (item.price - cart.lines()[0].unitPrice) * 10;
      expect(cart.totals().volumeDiscount).toBeCloseTo(expected, 2);
    });

    it('vide entièrement le panier', () => {
      cart.add(product('CHEM-ACN-025'), 3);
      cart.clear();

      expect(cart.lines()).toEqual([]);
      expect(cart.totals().totalTtc).toBe(0);
    });
  });

  describe('enregistrement sur le serveur', () => {
    it('enregistre chaque modification dans le panier invité de ce navigateur', () => {
      server = new MockCartApi();
      setUp(server);

      cart.add(product('CHEM-ACN-025'), 2);
      cart.add(product('EPI-GLV-100B'));
      cart.setQuantity(product('CHEM-ACN-025').id, 5);

      const cartId = localStorage.getItem('labeco.cart.id');
      expect(cartId).toBeTruthy();
      expect(server.carts.get(`guest:${cartId}`)).toEqual([
        { ref: 'CHEM-ACN-025', quantity: 5 },
        { ref: 'EPI-GLV-100B', quantity: 1 },
      ]);
      expect(cart.sync()).toBe('synced');
    });

    it('reprend au chargement le panier tenu par le serveur', () => {
      server = new MockCartApi();
      localStorage.setItem('labeco.cart.id', 'id-de-test');
      server.carts.set('guest:id-de-test', [{ ref: 'EPI-GLV-100B', quantity: 4 }]);
      setUp(server);

      TestBed.tick();

      expect(cart.lines().map((line) => [line.product.ref, line.quantity])).toEqual([
        ['EPI-GLV-100B', 4],
      ]);
    });

    it('à la connexion, le panier invité rejoint celui du compte', async () => {
      server = new MockCartApi();
      server.carts.set('user', [{ ref: 'CHEM-ACN-025', quantity: 1 }]);
      setUp(server);
      TestBed.tick();
      cart.add(product('CHEM-ACN-025'), 2);
      cart.add(product('EPI-GLV-100B'));

      await new Promise<void>((resolve) =>
        TestBed.inject(AuthService)
          .login({ email: 'client@labeco.ma', password: 'labeco' })
          .subscribe(() => resolve()),
      );
      TestBed.tick();

      expect(server.carts.get('user')).toEqual([
        { ref: 'CHEM-ACN-025', quantity: 3 },
        { ref: 'EPI-GLV-100B', quantity: 1 },
      ]);
      expect(localStorage.getItem('labeco.cart.id')).toBeNull();
      expect(cart.count()).toBe(4);
    });

    it('à la déconnexion, le panier quitte l’appareil mais reste sur le compte', async () => {
      server = new MockCartApi();
      setUp(server);
      const auth = TestBed.inject(AuthService);
      await new Promise<void>((resolve) =>
        auth.login({ email: 'client@labeco.ma', password: 'labeco' }).subscribe(() => resolve()),
      );
      TestBed.tick();
      cart.add(product('CHEM-ACN-025'), 2);

      auth.logout();
      TestBed.tick();

      expect(cart.lines()).toEqual([]);
      expect(server.carts.get('user')).toEqual([{ ref: 'CHEM-ACN-025', quantity: 2 }]);
    });

    it('garde le panier sur l’appareil quand le serveur ne répond pas, puis le renvoie en entier', () => {
      const replaced: ServerCart['lines'][] = [];
      let down = true;
      const flaky = new (class extends MockCartApi {
        override add(cartId: string | null, ref: string, quantity: number): Observable<ServerCart> {
          return down ? throwError(() => new Error('503')) : super.add(cartId, ref, quantity);
        }
        override replace(
          cartId: string | null,
          lines: ServerCart['lines'],
        ): Observable<ServerCart> {
          replaced.push(lines);
          return super.replace(cartId, lines);
        }
      })();
      setUp(flaky);

      cart.add(product('CHEM-ACN-025'), 2);
      expect(cart.sync()).toBe('offline');
      expect(cart.count()).toBe(2);

      down = false;
      cart.add(product('EPI-GLV-100B'));

      expect(cart.sync()).toBe('synced');
      expect(replaced.at(-1)).toEqual([
        { ref: 'CHEM-ACN-025', quantity: 2 },
        { ref: 'EPI-GLV-100B', quantity: 1 },
      ]);
    });

    it('ne reprend pas comme panier invité le panier d’un compte dont la session a expiré', () => {
      localStorage.setItem(
        'labeco.cart.v1',
        JSON.stringify({ owner: 'user:u1', lines: [{ ref: 'CHEM-ACN-025', quantity: 2 }] }),
      );
      setUp(new MockCartApi());

      expect(cart.lines()).toEqual([]);
    });

    it('reprend un panier enregistré avant l’arrivée de cart-service', () => {
      server = new MockCartApi();
      localStorage.setItem(
        'labeco.cart.v1',
        JSON.stringify([{ ref: 'EPI-GLV-100B', quantity: 3 }]),
      );
      setUp(server);

      TestBed.tick();

      const cartId = localStorage.getItem('labeco.cart.id');
      expect(server.carts.get(`guest:${cartId}`)).toEqual([{ ref: 'EPI-GLV-100B', quantity: 3 }]);
      expect(cart.count()).toBe(3);
    });
  });
});
