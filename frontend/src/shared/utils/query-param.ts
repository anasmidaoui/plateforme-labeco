import { Signal, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { map } from 'rxjs';

export interface QueryParamSignal {
  /** Valeur courante du paramètre, chaîne vide s'il est absent. */
  readonly value: Signal<string>;
  /** Écrit le paramètre dans l'URL (retiré s'il est vide), sans empiler l'historique. */
  set(next: string): void;
}

/**
 * Paramètre d'URL exposé comme un signal, pour qu'un filtre saisi à l'écran
 * soit partageable et puisse être posé depuis un autre composant — la barre
 * de recherche de la console alimente ainsi les listes de commandes et de
 * produits. À appeler dans un contexte d'injection.
 */
export function queryParamSignal(name: string): QueryParamSignal {
  const route = inject(ActivatedRoute);
  const router = inject(Router);
  const value = toSignal(route.queryParamMap.pipe(map((params) => params.get(name) ?? '')), {
    initialValue: route.snapshot.queryParamMap.get(name) ?? '',
  });
  return {
    value,
    set: (next) =>
      router.navigate([], {
        relativeTo: route,
        queryParams: { [name]: next || null },
        queryParamsHandling: 'merge',
        // Une entrée d'historique par frappe rendrait « Précédent » inutilisable.
        replaceUrl: true,
      }),
  };
}
