# LabEco Maroc — front B2B de vente de produits chimiques

Front-end Angular de la plateforme d'approvisionnement de laboratoire LabEco Maroc.
**Deux applications** dans le même projet :

- **la boutique** (`src/app`) : catalogue, devis, panier, commande, espace client ;
- **la console d'administration** (`src/admin`) : commandes, facturation, catalogue,
  messages clients — un site à part, à sa propre adresse.

Le code commun (API, modèles, services, pipes, composants) est dans `src/core` et
`src/shared`. Les écrans reprennent le projet Stitch « LabEco B2B E-Commerce » et son
design system « Clinical Precision ». Les données viennent des services Spring Boot
(voir le README racine).

## Démarrer

```bash
npm install          # voir la note npm ci-dessous
npm start            # boutique : http://localhost:4200
npm run start:admin  # console  : http://localhost:4201
npm test             # tests unitaires (Vitest) des deux applications
npm run build        # build de production : dist/labeco (boutique) et dist/admin (console)
```

**Note npm.** `npm@10.9.2` échoue à résoudre les peer deps de Vitest 4
(`Cannot read properties of null (reading 'edgesOut')`). Installez avec un npm plus
récent : `npx -y npm@11 install`, ou mettez npm à jour globalement.

**Note Node.** Le projet est en Angular 21 parce que Angular 22 exige Node ≥ 22.22.3
alors que la machine tourne en 22.15. Après une mise à jour de Node, `ng update
@angular/core @angular/cli` suffit pour passer en 22.

## Comptes de démonstration

| Rôle | E-mail | Mot de passe | Où se connecter |
|---|---|---|---|
| Client B2B | `client@labeco.ma` | `labeco` | la boutique, `/connexion` → `/compte` |
| Administrateur | `admin@labeco.ma` | `labeco` | la console, `/connexion` → tableau de bord |

Chaque site refuse le compte de l'autre : un administrateur ne se connecte pas sur
la boutique, un client pas sur la console. Un bouton de chaque page de connexion
pré-remplit le compte de démonstration du site.

## Écrans

| Route | Écran |
|---|---|
| `/` | Accueil : hero, divisions, campagne, accès rapides, sélection du moment |
| `/catalogue` | Catalogue filtrable (division, disponibilité, prix, danger, marque), grille ou liste, pagination |
| `/recherche?q=` | Résultats de recherche, termes associés, répartition par division |
| `/produit/:slug` | Fiche produit : galerie, barème dégressif, dossier réglementaire, onglets, produits associés |
| `/panier` | Panier, paliers de remise, franco de port, conversion en devis |
| `/devis` | Demande de cotation B2B en 4 blocs, lignes dynamiques, estimation |
| `/commande` | Tunnel de commande en 3 étapes (livraison, règlement, vérification) |
| `/connexion`, `/inscription`, `/mot-de-passe-oublie` | Parcours de compte |
| `/compte` | Espace client B2B (protégé) |
| `/contact`, `/a-propos`, `/cgv`… | Assistance et pages d'information |
| `/facture/:id` | Facture imprimable (protégée) |

**Console** (application `admin`, port 4201 en développement, 8090 en conteneur) :

| Route | Écran |
|---|---|
| `/connexion` | Connexion réservée aux administrateurs (session de 2 h) |
| `/` | Tableau de bord |
| `/commandes`, `/factures`, `/facture/:id` | Commandes, facturation, facture imprimable |
| `/catalogue` | Gestion du catalogue : fiche, prix, stock, archivage, export CSV |
| `/marques` | Marques : ajout, modification du nom et du site, logo |
| `/messages` | Messages reçus par la page Contact |

## Architecture

```
src/
├── app/              LA BOUTIQUE — point d'entrée src/main.ts
│   ├── layout/       en-tête, pied de page, assistant IA, coquille
│   └── features/     un dossier par écran, chargé en lazy loading
├── admin/            LA CONSOLE — point d'entrée src/admin/main.ts
│   ├── login/        connexion réservée aux administrateurs
│   ├── layout/       coquille de la console
│   ├── pages/        tableau de bord, commandes, factures, catalogue, messages
│   └── api/          AdminCatalogApi (fiche, prix, stock)
├── core/             COMMUN AUX DEUX
│   ├── api/          frontière avec le backend : classes abstraites + Http* / Mock*
│   ├── data/         entreprise, marques, pages d'information, adresses des sites
│   ├── guards/       authGuard (boutique), adminGuard (console)
│   ├── interceptors/ authInterceptor : pose le jeton, ferme la session sur un 401
│   ├── models/       types métier (catalogue, commerce, factures, utilisateur)
│   └── services/     état en signaux : auth, catalogue, panier, commandes, factures
└── shared/           COMMUN AUX DEUX : pipes, utilitaires, composants, facture
```

`AUTH_SPACE` (`boutique` par défaut, `console` dans `src/admin/app.config.ts`)
indique à `AuthService` sur quel site il tourne : clé de session, rôle accepté,
site transmis à la connexion.

Angular 21 en **standalone + signaux + zoneless**, routage par `loadComponent`,
formulaires réactifs sur les écrans de saisie.

### Brancher une vraie API

Les composants ne connaissent que `CatalogApi`, `CommerceApi` et `AuthApi`. Pour passer
au backend réel, écrivez une implémentation HTTP et changez les providers dans
[`src/app/app.config.ts`](src/app/app.config.ts) (boutique) et
[`src/admin/app.config.ts`](src/admin/app.config.ts) (console) :

```ts
{ provide: CatalogApi,  useClass: HttpCatalogApi },
{ provide: CommerceApi, useClass: HttpCommerceApi },
{ provide: AuthApi,     useClass: HttpAuthApi },
```

`provideHttpClient(withInterceptors([authInterceptor]))` est déjà en place : le jeton
de session est automatiquement ajouté aux requêtes sortantes.

## Design system

Les tokens Stitch (couleurs, typographies, rayons, espacements) sont portés en Tailwind 4
dans le bloc `@theme` de [`src/styles.css`](src/styles.css). Les noms sont identiques à
ceux des maquettes, donc le markup Stitch reste valable : `bg-surface-container-lowest`,
`text-headline-xl`, `px-gutter`, `font-code-md`…

Deux points d'attention hérités du passage de Tailwind 3 (Stitch) à Tailwind 4 :

- la classe `rounded` vaut 0.25rem en v4 contre 0.125rem chez Stitch — l'utilitaire est
  redéfini en fin de fichier ;
- `shadow-sm` a décalé d'un cran entre les deux versions — la valeur v3 est restaurée
  via `--shadow-sm`.

Typographies : **IBM Plex Sans** pour le texte, **Inter** pour les références,
CAS, lots et montants (`font-code-*`). Icônes : **Material Symbols Outlined**. Toutes
sont auto-hébergées dans `src/fonts/` (voir `src/fonts.css`).

Les visuels produits (`public/assets/img/`) proviennent des maquettes Stitch.

## Règles métier implémentées

- **Prix** affichés en DH HT, TVA marocaine à 20 %, franco de port au-delà de 3 000 DH HT
  (sinon 180 DH) — constantes dans `cart-service.ts`.
- **Barème dégressif** à 4 paliers (1, 5, 10, 25 unités : 0, −4, −9, −14 %), appliqué
  automatiquement au panier et affiché sur la fiche produit.
- **Panier** conservé par cart-service (Redis), copie locale en secours.
- **Session** : jeton JWT d'identity-service, 8 heures sur la boutique, 2 heures sur la console.
- **Assistant IA** : panneau d'interface qui répond à partir du catalogue local
  (recherche par CAS, résumé FDS, compatibilité EPI). À remplacer par un vrai service
  conversationnel dans `ai-assistant-service.ts`.

## Tests

92 tests unitaires (Vitest), boutique, console et code commun, sur la logique qui
coûte cher en cas de régression, notamment :

- `cart-service.spec.ts` — cumul des lignes, paliers, TVA, franco de port, remise volume ;
- `catalog-service.spec.ts` — recherche accent-insensible, CAS, facettes, tris ;
- `guards.spec.ts` — redirections des guards, cycle de session, séparation des
  sites (la boutique refuse un admin, la console un client) ;
- `dirham-pipe.spec.ts` — format monétaire.

```bash
npm test
```

## Limites connues

- Données et actions simulées : aucun paiement, aucun envoi d'e-mail, les boutons
  d'export (PDF, CSV) sont inertes.
- Interface en français uniquement ; le sélecteur FR/AR est présent mais inactif.
- Les libellés sont écrits dans les templates : prévoir `@angular/localize` avant
  d'ajouter l'arabe et sa mise en page RTL.
