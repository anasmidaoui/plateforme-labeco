import { Category, QuickAccessItem } from '../models/catalog';

/** Les huit divisions affichées sur l'accueil, dans l'ordre des maquettes. */
export const CATEGORIES: Category[] = [
  {
    id: 'chimie',
    slug: 'produits-chimiques-reactifs',
    name: 'Produits Chimiques & Réactifs purs',
    icon: 'science',
    bullets: [
      'Solvants purs pour HPLC & LC-MS',
      'Acides & bases concentrées certifiés',
      'Sels minéraux & étalons primaires',
    ],
    description:
      "Solvants, acides, bases et étalons primaires livrés avec certificat d'analyse par lot et fiche de données de sécurité à jour.",
    productCount: 4820,
  },
  {
    id: 'chromatographie',
    slug: 'chromatographie-spectrometrie',
    name: 'Chromatographie & Spectrométrie',
    icon: 'bubble_chart',
    bullets: [
      'Colonnes C18 analytiques et capillaires',
      'Flacons échantillonneurs & septa PTFE',
      'Cuves spectrophotométrie en quartz',
    ],
    description:
      'Colonnes, consommables passeur automatique et optiques de mesure pour vos chaînes HPLC, GC et spectrophotométrie UV-visible.',
    productCount: 2140,
  },
  {
    id: 'consommables',
    slug: 'consommables-plasturgie',
    name: 'Consommables & Plasturgie stérile',
    icon: 'colorize',
    bullets: [
      'Pointes à filtre certifiées RNase/DNase',
      'Tubes coniques 15mL & 50mL Falcon',
      'Membranes & filtres seringues PVDF/PTFE',
    ],
    description:
      'Plasturgie stérile certifiée sans RNase, DNase ni endotoxines, conditionnée en salle blanche et tracée par numéro de lot.',
    productCount: 6310,
  },
  {
    id: 'verrerie',
    slug: 'verrerie-classe-a',
    name: 'Verrerie de Laboratoire classe A',
    icon: 'water_drop',
    bullets: [
      'Fioles jaugées certifiées avec certificat individuel',
      'Béchers et fioles Erlenmeyer Borosilicate 3.3',
      'Burettes à robinet téflon classe AS',
    ],
    description:
      'Verrerie borosilicate 3.3 de classe A, étalonnée individuellement et fournie avec son certificat de conformité DIN EN ISO.',
    productCount: 1580,
  },
  {
    id: 'equipements',
    slug: 'equipements-centrifugeuses',
    name: 'Équipements & Centrifugeuses',
    icon: 'cyclone',
    bullets: [
      'Centrifugeuses ventilées & réfrigérées',
      'Agitateurs magnétiques chauffants numériques',
      'Balances analytiques de précision 0.1 mg',
    ],
    description:
      'Instruments de paillasse installés, qualifiés IQ/OQ et couverts par un contrat de métrologie annuel sur tout le Maroc.',
    productCount: 940,
  },
  {
    id: 'securite',
    slug: 'securite-sorbonnes-epi',
    name: 'Sécurité, Sorbonnes & EPI',
    icon: 'masks',
    bullets: [
      'Gants nitrile chimiquement résistants EN 374',
      'Sorbonnes de laboratoire & hottes à flux laminaire',
      'Armoires de sécurité coupe-feu 90 minutes',
    ],
    description:
      'Équipements de protection individuelle et collective conformes EN 374, EN 455 et NF EN 14470-1 pour le stockage de produits inflammables.',
    productCount: 1270,
  },
  {
    id: 'life-science',
    slug: 'sciences-de-la-vie-pcr',
    name: 'Sciences de la Vie & PCR',
    icon: 'biotech',
    bullets: [
      'Plaques qPCR 96 puits et scellages optiques',
      "Kits d'extraction ADN/ARN certifiés CE-IVD",
      'Milieux de culture microbiologique déshydratés',
    ],
    description:
      'Réactifs de biologie moléculaire expédiés sous chaîne du froid contrôlée, avec relevé de température joint à la livraison.',
    productCount: 1830,
  },
  {
    id: 'mobilier',
    slug: 'mobilier-technique-paillasses',
    name: 'Mobilier technique & Paillasses',
    icon: 'table_restaurant',
    bullets: [
      'Paillasses avec revêtement résine Trespa TopLab',
      'Robinetterie laboratoire gaz et eau déminéralisée',
      'Sièges ESD ergonomiques pour salle blanche',
    ],
    description:
      "Aménagement complet de plateformes techniques : étude d'implantation, fabrication sur mesure et pose par nos équipes.",
    productCount: 520,
  },
];

/**
 * Bloc « Recherches rapides par typologie » de l'accueil.
 *
 * Chaque `query` est vérifiée sur le catalogue VWR importé : la recherche
 * exige tous les mots, en préfixe. Une requête trop précise ne renvoie rien
 * (« micropipette autoclavable » : 0 résultat), et un mot court déborde
 * (« pétri » trouve « pétrole »). Le catalogue ne contient ni micropipettes,
 * ni boîtes de Pétri, ni solvants HPLC : ne pas les remettre ici sans les
 * avoir importés.
 */
export const QUICK_ACCESS: QuickAccessItem[] = [
  {
    label: 'Pipettes Sérologiques',
    detail: 'Verre & plastique stérile',
    image: 'assets/img/sterile-individually-wrapped-10ml-polystyrene-serological-46.jpg',
    imageAlt: 'Pipettes sérologiques stériles en polystyrène, emballées individuellement, sur une paillasse.',
    query: 'pipettes sérologiques',
  },
  {
    label: 'Gants en Nitrile',
    detail: 'Usage unique & salle propre',
    image: 'assets/img/boite-de-gants-de-protection-en-03.jpg',
    imageAlt: 'Boîte de gants de protection en nitrile bleu stérile pour chimiste.',
    query: 'gants nitrile',
  },
  {
    label: 'Chromatographie HPLC',
    detail: 'Colonnes & accessoires',
    image: 'assets/img/bouteille-ambree-de-solvant-pour-chromatographie-04.jpg',
    imageAlt:
      'Bouteille ambrée de solvant pour chromatographie liquide à haute performance avec étiquette technique.',
    query: 'HPLC',
  },
  {
    label: 'Centrifugeuses',
    detail: 'Micro & réfrigérées',
    image: 'assets/img/centrifugeuse-numerique-de-paillasse-compacte-moderne-09.jpg',
    imageAlt: 'Centrifugeuse numérique de paillasse compacte dans un laboratoire.',
    query: 'centrifugeuses',
  },
  {
    label: 'Tubes de Laboratoire',
    detail: 'Culture, cryo & stockage',
    image: 'assets/img/sterile-polypropylene-50ml-centrifuge-falcon-tubes-42.jpg',
    imageAlt: 'Portoir de tubes à centrifuger stériles de 50 mL en polypropylène à bouchon bleu.',
    query: 'tubes',
  },
];
