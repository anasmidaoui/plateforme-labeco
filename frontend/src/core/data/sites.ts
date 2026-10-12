/**
 * Adresses des deux sites : la boutique (clients) et la console (personnel
 * LabEco). Ce sont deux origines distinctes : le navigateur isole leurs
 * sessions, un jeton d'administrateur n'est jamais stocké par la boutique.
 *
 * Elles arrivent au chargement par /env.js, avant l'application :
 * - en développement, public/env.js (ports d'ng serve : 4200 et 4201) ;
 * - en conteneur, nginx génère /env.js d'après SHOP_URL et CONSOLE_URL.
 * Changer d'adresse ne demande donc pas de recompiler.
 */
export interface Sites {
  boutique: string;
  console: string;
}

declare global {
  interface Window {
    LABECO_SITES?: Partial<Sites>;
  }
}

const DEFAULTS: Sites = {
  boutique: 'http://localhost:4200',
  console: 'http://localhost:4201',
};

const withoutTrailingSlash = (url: string): string => url.replace(/\/+$/, '');

const injected: Partial<Sites> = (typeof window !== 'undefined' && window.LABECO_SITES) || {};

export const SITES: Sites = {
  boutique: withoutTrailingSlash(injected.boutique || DEFAULTS.boutique),
  console: withoutTrailingSlash(injected.console || DEFAULTS.console),
};
