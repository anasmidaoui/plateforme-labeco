import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { App } from './app';
import { routes } from './app.routes';
import { AssistantApi, OfflineAssistantApi } from '../core/api/assistant-api';
import { AuthApi } from '../core/api/auth-api';
import { MockAuthApi } from '../core/api/auth-api.mock';
import { CartApi, MockCartApi } from '../core/api/cart-api';
import { CatalogApi, MockCatalogApi } from '../core/api/catalog-api';
import { CommerceApi, MockCommerceApi } from '../core/api/commerce-api';
import { LocalSearchApi, SearchApi } from '../core/api/search-api';

describe('App', () => {
  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter(routes),
        { provide: CatalogApi, useClass: MockCatalogApi },
        { provide: CommerceApi, useClass: MockCommerceApi },
        { provide: AuthApi, useClass: MockAuthApi },
        { provide: CartApi, useClass: MockCartApi },
        { provide: SearchApi, useClass: LocalSearchApi },
        { provide: AssistantApi, useClass: OfflineAssistantApi },
      ],
    }).compileComponents();
  });

  it('monte la coquille applicative', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    expect(fixture.componentInstance).toBeTruthy();
  });
});
