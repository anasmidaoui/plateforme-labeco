import {
  HazardClass,
  Product,
  ProductDocument,
  SpecItem,
  StockStatus,
} from '../models/catalog';

const IMG = 'assets/img/';

/**
 * Saisie compacte du catalogue : seuls les champs qui varient réellement d'un
 * produit à l'autre sont écrits ici, `buildProduct` complète le reste
 * (slug, paliers dégressifs, documents réglementaires, mots-clés).
 */
interface RawProduct {
  ref: string;
  name: string;
  shortName: string;
  brand?: string;
  categoryId: string;
  subCategory: string;
  cas?: string;
  formula?: string;
  purity?: string;
  molarMass?: string;
  packaging: string;
  unit?: string;
  price: number;
  stockStatus: StockStatus;
  stockQty: number;
  leadTime?: string;
  rating: number;
  reviewCount: number;
  image: string;
  imageAlt: string;
  gallery?: { src: string; label: string }[];
  hazards?: HazardClass[];
  coldChain?: string;
  highlights: string[];
  specs?: SpecItem[];
  description: string;
  keywords?: string[];
  isNew?: boolean;
  isPromo?: boolean;
}

const slugify = (value: string): string =>
  value
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    // Les unit\u00e9s scientifiques doivent rester lisibles dans l'URL.
    .replace(/\u00b5/g, 'u')
    .replace(/\u00b0/g, 'deg')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '');

const round = (value: number): number => Math.round(value * 100) / 100;

/** Grille dégressive standard LabEco : -4 %, -9 % puis -14 % HT. */
const buildTiers = (price: number) => [
  { minQty: 1, unitPrice: price },
  { minQty: 5, unitPrice: round(price * 0.96) },
  { minQty: 10, unitPrice: round(price * 0.91) },
  { minQty: 25, unitPrice: round(price * 0.86) },
];

const buildDocuments = (raw: RawProduct): ProductDocument[] => {
  const docs: ProductDocument[] = [];
  if (raw.cas || (raw.hazards?.length ?? 0) > 0) {
    docs.push({ type: 'FDS', label: `FDS ${raw.ref} — conforme CLP/GHS`, size: '310 Ko' });
    docs.push({ type: 'CoA', label: `Certificat d'analyse du lot en cours`, size: '180 Ko' });
  }
  docs.push({ type: 'Fiche technique', label: `Fiche technique ${raw.shortName}`, size: '420 Ko' });
  if (raw.categoryId === 'equipements') {
    docs.push({ type: 'Notice', label: "Notice d'utilisation et de maintenance", size: '2,4 Mo' });
    docs.push({ type: 'Certificat', label: 'Certificat de conformité CE', size: '120 Ko' });
  }
  if (raw.categoryId === 'verrerie') {
    docs.push({ type: 'Certificat', label: 'Certificat individuel de calibration', size: '95 Ko' });
  }
  return docs;
};

const buildSpecs = (raw: RawProduct): SpecItem[] => {
  const specs: SpecItem[] = [{ label: 'Référence', value: raw.ref, mono: true }];
  if (raw.cas) specs.push({ label: 'Numéro CAS', value: raw.cas, mono: true });
  if (raw.formula) specs.push({ label: 'Formule', value: raw.formula, mono: true });
  if (raw.molarMass) specs.push({ label: 'Masse molaire', value: raw.molarMass, mono: true });
  if (raw.purity) specs.push({ label: 'Pureté / grade', value: raw.purity });
  specs.push({ label: 'Conditionnement', value: raw.packaging });
  if (raw.coldChain) specs.push({ label: 'Conservation', value: raw.coldChain });
  specs.push({ label: 'Marque', value: raw.brand ?? 'LabEco' });
  return [...specs, ...(raw.specs ?? [])];
};

const buildProduct = (raw: RawProduct, index: number): Product => ({
  id: `p${String(index + 1).padStart(3, '0')}`,
  ref: raw.ref,
  slug: slugify(`${raw.shortName}-${raw.ref}`),
  name: raw.name,
  shortName: raw.shortName,
  brand: raw.brand ?? 'LabEco',
  categoryId: raw.categoryId,
  subCategory: raw.subCategory,
  cas: raw.cas,
  formula: raw.formula,
  purity: raw.purity,
  molarMass: raw.molarMass,
  packaging: raw.packaging,
  unit: raw.unit ?? 'unité',
  price: raw.price,
  priceTiers: buildTiers(raw.price),
  stockStatus: raw.stockStatus,
  stockQty: raw.stockQty,
  leadTime: raw.leadTime ?? '48h',
  rating: raw.rating,
  reviewCount: raw.reviewCount,
  image: IMG + raw.image,
  imageAlt: raw.imageAlt,
  gallery: (raw.gallery ?? []).map((view) => ({ ...view, src: IMG + view.src })),
  hazards: raw.hazards ?? [],
  coldChain: raw.coldChain,
  highlights: raw.highlights,
  specs: buildSpecs(raw),
  documents: buildDocuments(raw),
  description: raw.description,
  keywords: [
    raw.ref,
    raw.shortName,
    raw.subCategory,
    raw.cas ?? '',
    raw.formula ?? '',
    ...(raw.keywords ?? []),
  ]
    .filter(Boolean)
    .map((k) => k.toLowerCase()),
  isNew: raw.isNew,
  isPromo: raw.isPromo,
});

const RAW_PRODUCTS: RawProduct[] = [
  // --- Produits chimiques & réactifs -------------------------------------
  {
    ref: 'CHEM-ACN-025',
    name: 'Acétonitrile qualité gradient HPLC 2.5 L • Pureté >99.9%',
    shortName: 'Acétonitrile gradient HPLC 2.5 L',
    categoryId: 'chimie',
    subCategory: 'Solvants HPLC',
    cas: '75-05-8',
    formula: 'C2H3N',
    molarMass: '41,05 g/mol',
    purity: '≥99,9% (GC)',
    packaging: 'Flacon verre ambré 2,5 L',
    unit: 'flacon',
    price: 420,
    stockStatus: 'in-stock',
    stockQty: 184,
    rating: 5,
    reviewCount: 64,
    image: 'flacon-de-2-5-litres-en-08.jpg',
    imageAlt:
      'Flacon de 2.5 litres en verre brun teinté étiqueté Acétonitrile pureté gradient HPLC avec bouchon de sécurité bleu scellé.',
    hazards: ['inflammable', 'toxique', 'irritant'],
    highlights: [
      'Filtré sur 0,2 µm, transmittance UV garantie à 190 nm',
      'Certificat analytique nominatif fourni par lot',
      'Bouchon inviolable et étiquetage CLP bilingue',
    ],
    specs: [{ label: 'Résidu après évaporation', value: '≤ 2 mg/L' }],
    description:
      "Solvant de référence pour la chromatographie liquide haute performance en mode gradient. Chaque lot est contrôlé en transmittance UV et livré avec son certificat d'analyse téléchargeable depuis l'espace client.",
    keywords: ['acetonitrile', 'solvant', 'hplc', 'gradient', 'chromatographie'],
  },
  {
    ref: 'CHEM-MEOH-025',
    name: 'Méthanol qualité gradient HPLC 2.5 L • Pureté >99.9%',
    shortName: 'Méthanol gradient HPLC 2.5 L',
    categoryId: 'chimie',
    subCategory: 'Solvants HPLC',
    cas: '67-56-1',
    formula: 'CH4O',
    molarMass: '32,04 g/mol',
    purity: '≥99,9% (GC)',
    packaging: 'Flacon verre ambré 2,5 L',
    unit: 'flacon',
    price: 310,
    stockStatus: 'in-stock',
    stockQty: 226,
    rating: 4.8,
    reviewCount: 41,
    image: 'laboratory-chemical-amber-glass-bottle-of-11.jpg',
    imageAlt:
      'Flacon de laboratoire en verre ambré de méthanol qualité gradient HPLC avec étiquette technique.',
    hazards: ['inflammable', 'toxique'],
    highlights: [
      'Faible absorbance UV, adapté aux détecteurs à barrette de diodes',
      'Teneur en eau contrôlée par Karl Fischer',
      'Traçabilité complète du lot au numéro de commande',
    ],
    description:
      "Méthanol de grade gradient pour phases mobiles exigeantes. Conditionné sous atmosphère inerte pour préserver la pureté jusqu'à l'ouverture.",
    keywords: ['methanol', 'solvant', 'hplc', 'phase mobile'],
  },
  {
    ref: 'CHEM-H2SO4-1L',
    name: 'Acide sulfurique 95-97% qualité analytique 1 L',
    shortName: 'Acide sulfurique 95-97% 1 L',
    categoryId: 'chimie',
    subCategory: 'Acides & bases',
    cas: '7664-93-9',
    formula: 'H2SO4',
    molarMass: '98,08 g/mol',
    purity: '95–97% (titrage)',
    packaging: 'Flacon verre 1 L avec surconditionnement',
    unit: 'flacon',
    price: 265,
    stockStatus: 'low-stock',
    stockQty: 9,
    rating: 4.7,
    reviewCount: 28,
    image: 'amber-glass-chemical-reagent-bottles-with-18.jpg',
    imageAlt:
      'Flacons de réactifs chimiques en verre ambré avec étiquettes de sécurité pour matières dangereuses.',
    hazards: ['corrosif', 'toxique'],
    leadTime: '72h',
    highlights: [
      'Expédition en colis ADR agréé matières dangereuses',
      'Teneurs en métaux lourds certifiées par ICP-MS',
      'Surconditionnement antichoc obligatoire inclus',
    ],
    description:
      "Acide sulfurique de qualité analytique pour minéralisation et préparation d'échantillons. Transport soumis à la réglementation ADR : la livraison est assurée par notre réseau agréé matières dangereuses.",
    keywords: ['acide', 'sulfurique', 'mineralisation', 'adr'],
  },
  {
    ref: 'CHEM-NACL-1K',
    name: 'Chlorure de sodium étalon primaire 1 kg',
    shortName: 'Chlorure de sodium étalon 1 kg',
    categoryId: 'chimie',
    subCategory: 'Étalons primaires',
    cas: '7647-14-5',
    formula: 'NaCl',
    molarMass: '58,44 g/mol',
    purity: '≥99,99% (argentimétrie)',
    packaging: 'Flacon PEHD 1 kg',
    unit: 'flacon',
    price: 180,
    stockStatus: 'in-stock',
    stockQty: 312,
    rating: 4.9,
    reviewCount: 52,
    image: 'chemical-amber-glass-bottle-of-high-32.jpg',
    imageAlt: 'Flacon de réactif chimique de haute pureté pour laboratoire d’analyse.',
    highlights: [
      'Titre certifié à 0,01% près',
      'Séché à 500 °C, prêt à l’emploi pour étalonnage',
      'Certificat de traçabilité NIST joint',
    ],
    description:
      "Étalon primaire destiné à l'étalonnage des solutions de nitrate d'argent et au contrôle des chaînes de titrage automatique.",
    keywords: ['etalon', 'nacl', 'titrage', 'argentimetrie'],
  },
  {
    ref: 'CLN-DECON-5L',
    name: 'Détergent alcalin de décontamination verrerie 5 L',
    shortName: 'Détergent décontamination 5 L',
    categoryId: 'chimie',
    subCategory: 'Nettoyage & décontamination',
    purity: 'Concentré à diluer 1–3%',
    packaging: 'Bidon PEHD 5 L',
    unit: 'bidon',
    price: 380,
    stockStatus: 'in-stock',
    stockQty: 74,
    rating: 4.6,
    reviewCount: 33,
    image: 'laboratory-decontamination-detergent-solution-bottle-for-36.jpg',
    imageAlt:
      'Bouteille de solution détergente de décontamination pour la verrerie de laboratoire.',
    hazards: ['irritant'],
    highlights: [
      'Sans phosphate, rinçage sans résidu interférent',
      'Compatible laveurs automatiques de verrerie',
      'Élimine les traces protéiques et les résidus de silice',
    ],
    description:
      'Détergent alcalin concentré pour le lavage manuel ou automatique de la verrerie de laboratoire, y compris les fioles jaugées de classe A.',
    keywords: ['detergent', 'decontamination', 'verrerie', 'lavage'],
  },

  // --- Chromatographie & spectrométrie ------------------------------------
  {
    ref: 'CHR-C18-250',
    name: 'Colonne HPLC C18 analytique 250 × 4,6 mm — 5 µm',
    shortName: 'Colonne C18 250 × 4,6 mm',
    brand: 'NovaSep',
    categoryId: 'chromatographie',
    subCategory: 'Colonnes analytiques',
    packaging: 'Colonne unitaire en étui de protection',
    unit: 'colonne',
    price: 4850,
    stockStatus: 'in-stock',
    stockQty: 26,
    rating: 4.8,
    reviewCount: 19,
    image: 'precision-scientific-borosilicate-volumetric-flask-class-16.jpg',
    imageAlt: 'Matériel de précision scientifique pour analyse chromatographique en laboratoire.',
    highlights: [
      'Silice ultra-pure endcappée, faible traînée des basiques',
      'Chromatogramme de contrôle individuel fourni',
      'Compatible UHPLC jusqu’à 400 bar',
    ],
    specs: [
      { label: 'Phase', value: 'Octadécylsilane (C18) endcappée' },
      { label: 'Taille de particule', value: '5 µm' },
      { label: 'Porosité', value: '100 Å' },
    ],
    description:
      'Colonne polyvalente pour le dosage des principes actifs et le contrôle qualité pharmaceutique, livrée avec son test de performance individuel.',
    keywords: ['colonne', 'c18', 'hplc', 'chromatographie'],
  },
  {
    ref: 'CHR-VIAL-2ML',
    name: 'Flacons échantillonneurs 2 mL avec septa PTFE/silicone (100)',
    shortName: 'Vials 2 mL septa PTFE (100)',
    categoryId: 'chromatographie',
    subCategory: 'Passeur automatique',
    packaging: 'Boîte de 100 flacons + bouchons',
    unit: 'boîte',
    price: 640,
    stockStatus: 'in-stock',
    stockQty: 158,
    rating: 4.7,
    reviewCount: 46,
    image: 'modern-clean-automated-clinical-biochemistry-laboratory-30.jpg',
    imageAlt: 'Flacons de laboratoire en verre pour passeur automatique de chromatographie.',
    highlights: [
      'Verre borosilicate type I, faible adsorption',
      'Septa pré-fendus pour aiguilles fines',
      'Compatibles passeurs Agilent, Shimadzu et Waters',
    ],
    description:
      'Flacons à sertir 2 mL destinés aux passeurs automatiques HPLC et GC, avec septa PTFE/silicone limitant l’évaporation.',
    keywords: ['vial', 'flacon', 'septa', 'passeur', 'gc'],
  },
  {
    ref: 'CHR-CUV-QTZ',
    name: 'Cuves spectrophotométriques en quartz 10 mm (paire)',
    shortName: 'Cuves quartz 10 mm (paire)',
    categoryId: 'chromatographie',
    subCategory: 'Spectrophotométrie',
    packaging: 'Coffret de 2 cuves appairées',
    unit: 'coffret',
    price: 1850,
    stockStatus: 'low-stock',
    stockQty: 7,
    rating: 4.9,
    reviewCount: 14,
    image: 'high-precision-ergonomic-laboratory-micropipette-in-31.jpg',
    imageAlt: 'Verrerie de précision en quartz sur paillasse de laboratoire stérile.',
    highlights: [
      'Transmission garantie de 190 à 2 500 nm',
      'Cuves appairées à 0,5% près',
      'Coffret de rangement antichoc fourni',
    ],
    description:
      'Paire de cuves en quartz suprasil pour mesures UV-visible, appairées en usine et accompagnées de leur certificat de transmission.',
    keywords: ['cuve', 'quartz', 'spectrophotometrie', 'uv'],
  },

  // --- Consommables & plasturgie ------------------------------------------
  {
    ref: 'TIP-FLT-1000-S',
    name: 'Pointes à filtre stériles 1000 µL RNase/DNase free — rack 10 × 96',
    shortName: 'Pointes à filtre 1000 µL (960)',
    categoryId: 'consommables',
    subCategory: 'Pointes de pipette',
    packaging: '10 racks de 96 pointes',
    unit: 'carton',
    price: 890,
    stockStatus: 'in-stock',
    stockQty: 143,
    rating: 4.9,
    reviewCount: 112,
    image: 'racks-of-sterile-aerosol-barrier-filter-35.jpg',
    imageAlt:
      'Racks de pointes de pipette stériles à filtre barrière aérosol de 1000 microlitres.',
    highlights: [
      'Filtre barrière hydrophobe anti-aérosols',
      'Certifiées sans RNase, DNase ni endotoxines',
      'Polypropylène vierge, faible rétention',
    ],
    description:
      'Pointes à filtre stériles pour applications de biologie moléculaire sensibles à la contamination croisée, conditionnées en salle blanche ISO 7.',
    keywords: ['pointe', 'tip', 'filtre', 'rnase', 'sterile', 'pipette'],
  },
  {
    ref: 'TIP-FLT-0010-S',
    name: 'Pointes à filtre stériles 10 µL longues — rack 10 × 96',
    shortName: 'Pointes à filtre 10 µL (960)',
    categoryId: 'consommables',
    subCategory: 'Pointes de pipette',
    packaging: '10 racks de 96 pointes',
    unit: 'carton',
    price: 745,
    stockStatus: 'in-stock',
    stockQty: 96,
    rating: 4.8,
    reviewCount: 87,
    image: 'laboratory-clear-sterile-pipette-filter-tips-13.jpg',
    imageAlt:
      'Pointes de pipette stériles à filtre en rack bleu, certifiées sans DNase ni RNase.',
    highlights: [
      'Format long pour tubes PCR et plaques 384 puits',
      'Graduation visible pour contrôle de prélèvement',
      'Racks rechargeables et autoclavables',
    ],
    description:
      'Pointes fines à filtre pour les faibles volumes en PCR et séquençage, compatibles avec les micropipettes du marché.',
    keywords: ['pointe', 'tip', '10ul', 'pcr', 'filtre'],
  },
  {
    ref: 'TIP-STD-0200-B',
    name: 'Pointes standard 200 µL en sachet (1 000)',
    shortName: 'Pointes standard 200 µL (1000)',
    categoryId: 'consommables',
    subCategory: 'Pointes de pipette',
    packaging: 'Sachet de 1 000 pointes',
    unit: 'sachet',
    price: 185,
    stockStatus: 'in-stock',
    stockQty: 480,
    rating: 4.5,
    reviewCount: 203,
    image: 'medical-polypropylene-micro-centrifuge-pipette-tips-24.jpg',
    imageAlt: 'Pointes de pipette en polypropylène médical en conditionnement vrac.',
    highlights: [
      'Universelles, compatibles la plupart des pipettes 20–200 µL',
      'Polypropylène autoclavable 121 °C',
      'Conditionnement économique pour usage courant',
    ],
    description:
      'Pointes jaunes universelles pour les prélèvements de routine, autoclavables et sans agent de démoulage.',
    keywords: ['pointe', 'tip', '200ul', 'universelle'],
  },
  {
    ref: 'CS-TB-50ML-ST',
    name: 'Tubes coniques 50 mL stériles à jupe — carton de 500',
    shortName: 'Tubes coniques 50 mL (500)',
    categoryId: 'consommables',
    subCategory: 'Tubes & microtubes',
    packaging: 'Carton de 500 tubes en portoirs',
    unit: 'carton',
    price: 1150,
    stockStatus: 'in-stock',
    stockQty: 62,
    rating: 4.8,
    reviewCount: 74,
    image: 'sterile-polypropylene-50ml-centrifuge-falcon-tubes-42.jpg',
    imageAlt:
      'Tubes de centrifugation coniques de 50 ml en polypropylène stérile avec bouchons étanches.',
    highlights: [
      'Résistance certifiée à 15 000 g',
      'Bouchon étanche à joint intégré',
      'Graduations imprimées et zone de marquage',
    ],
    description:
      'Tubes coniques à jupe stable pour la centrifugation et le stockage d’échantillons, stérilisés par irradiation gamma.',
    keywords: ['tube', 'falcon', '50ml', 'conique', 'centrifugation'],
  },
  {
    ref: 'CS-PETRI-90',
    name: 'Boîtes de Pétri stériles 90 mm à 3 ergots — carton de 500',
    shortName: 'Boîtes de Pétri 90 mm (500)',
    categoryId: 'consommables',
    subCategory: 'Microbiologie',
    packaging: 'Carton de 500 boîtes sous sachets de 20',
    unit: 'carton',
    price: 720,
    stockStatus: 'in-stock',
    stockQty: 118,
    rating: 4.7,
    reviewCount: 58,
    image: 'empilement-geometrique-et-net-de-boites-06.jpg',
    imageAlt:
      'Empilement de boîtes de Pétri transparentes stériles en polystyrène cristal.',
    highlights: [
      'Polystyrène cristal, lecture optique sans déformation',
      'Trois ergots d’aération pour culture aérobie',
      'Empilables et marquables au feutre solvant',
    ],
    description:
      'Boîtes de Pétri stériles pour ensemencement microbiologique, conditionnées par 20 pour limiter les ruptures de stérilité.',
    keywords: ['petri', 'microbiologie', 'culture', 'sterile'],
  },
  {
    ref: 'SER-PIP-10ML',
    name: 'Pipettes sérologiques stériles 10 mL emballage individuel (200)',
    shortName: 'Pipettes sérologiques 10 mL (200)',
    categoryId: 'consommables',
    subCategory: 'Pipettes sérologiques',
    packaging: 'Carton de 200 pipettes',
    unit: 'carton',
    price: 615,
    stockStatus: 'in-stock',
    stockQty: 87,
    rating: 4.7,
    reviewCount: 39,
    image: 'sterile-individually-wrapped-10ml-polystyrene-serological-46.jpg',
    imageAlt:
      'Pipettes sérologiques stériles de 10 ml en polystyrène emballées individuellement.',
    highlights: [
      'Code couleur normalisé pour identification rapide',
      'Graduation négative pour vidange totale',
      'Bouchon filtrant anti-contamination',
    ],
    description:
      'Pipettes sérologiques stériles pour culture cellulaire, emballées individuellement sous papier/plastique pelable.',
    keywords: ['pipette', 'serologique', '10ml', 'culture cellulaire'],
  },
  {
    ref: 'SER-PIP-25ML',
    name: 'Pipettes sérologiques stériles 25 mL emballage individuel (150)',
    shortName: 'Pipettes sérologiques 25 mL (150)',
    categoryId: 'consommables',
    subCategory: 'Pipettes sérologiques',
    packaging: 'Carton de 150 pipettes',
    unit: 'carton',
    price: 690,
    stockStatus: 'in-stock',
    stockQty: 54,
    rating: 4.6,
    reviewCount: 22,
    image: 'pack-of-25ml-serological-pipettes-with-47.jpg',
    imageAlt:
      'Pack de pipettes sérologiques de 25 ml avec bandes de couleur rouge en emballage stérile.',
    highlights: [
      'Bande rouge normalisée 25 mL',
      'Paroi mince pour écoulement rapide',
      'Stérilisées par oxyde d’éthylène',
    ],
    description:
      'Grand volume pour la préparation de milieux et le repiquage de cultures, avec graduation lisible à 0,2 mL.',
    keywords: ['pipette', 'serologique', '25ml'],
  },
  {
    ref: 'SER-PIP-05ML',
    name: 'Pipettes sérologiques stériles 5 mL emballage individuel (250)',
    shortName: 'Pipettes sérologiques 5 mL (250)',
    categoryId: 'consommables',
    subCategory: 'Pipettes sérologiques',
    packaging: 'Carton de 250 pipettes',
    unit: 'carton',
    price: 520,
    stockStatus: 'in-stock',
    stockQty: 132,
    rating: 4.6,
    reviewCount: 31,
    image: 'sterile-5ml-serological-pipette-with-distinct-48.jpg',
    imageAlt: 'Pipette sérologique stérile de 5 ml avec bande de couleur bleue distinctive.',
    highlights: [
      'Bande bleue normalisée 5 mL',
      'Graduation tous les 0,1 mL',
      'Emballage pelable à ouverture aseptique',
    ],
    description:
      'Format courant pour les prélèvements de milieu en culture cellulaire et les dilutions en série.',
    keywords: ['pipette', 'serologique', '5ml'],
  },
  {
    ref: 'SER-PIP-50ML',
    name: 'Pipettes sérologiques stériles 50 mL emballage individuel (100)',
    shortName: 'Pipettes sérologiques 50 mL (100)',
    categoryId: 'consommables',
    subCategory: 'Pipettes sérologiques',
    packaging: 'Carton de 100 pipettes',
    unit: 'carton',
    price: 780,
    stockStatus: 'low-stock',
    stockQty: 11,
    rating: 4.5,
    reviewCount: 17,
    image: 'high-volume-50ml-serological-pipette-with-49.jpg',
    imageAlt: 'Pipette sérologique de grand volume 50 ml avec graduations noires.',
    highlights: [
      'Grand volume pour préparation de milieux',
      'Renfort de paroi limitant la flexion',
      'Compatible pipeteurs électroniques',
    ],
    description:
      'Pipette de très grand volume pour le transfert rapide de milieux stériles en bioproduction et en culture cellulaire.',
    keywords: ['pipette', 'serologique', '50ml'],
  },

  // --- Verrerie ------------------------------------------------------------
  {
    ref: 'VER-FIOLE-100',
    name: 'Fiole jaugée classe A 100 mL avec certificat individuel',
    shortName: 'Fiole jaugée classe A 100 mL',
    categoryId: 'verrerie',
    subCategory: 'Fioles jaugées',
    packaging: 'Fiole unitaire avec bouchon PE',
    unit: 'unité',
    price: 240,
    stockStatus: 'in-stock',
    stockQty: 205,
    rating: 4.9,
    reviewCount: 91,
    image: 'photographie-ultra-haute-definition-et-clinique-01.jpg',
    imageAlt:
      'Fiole jaugée en verre borosilicate transparent posée sur une paillasse blanche stérile.',
    highlights: [
      'Borosilicate 3.3, tolérance classe A',
      'Certificat de calibration individuel numéroté',
      'Trait de jauge émaillé haute lisibilité',
    ],
    description:
      'Fiole jaugée de classe A conforme DIN EN ISO 1042, livrée avec son certificat individuel exigé par les audits qualité.',
    keywords: ['fiole', 'jaugee', 'classe a', 'verrerie', 'volumetrie'],
  },
  {
    ref: 'VER-BECH-250',
    name: 'Béchers borosilicate 3.3 forme basse 250 mL (lot de 10)',
    shortName: 'Béchers 250 mL (lot de 10)',
    categoryId: 'verrerie',
    subCategory: 'Béchers & erlenmeyers',
    packaging: 'Lot de 10 béchers',
    unit: 'lot',
    price: 430,
    stockStatus: 'in-stock',
    stockQty: 76,
    rating: 4.7,
    reviewCount: 44,
    image: 'clear-sterile-laboratory-robotic-automation-pipette-27.jpg',
    imageAlt: 'Verrerie et consommables de laboratoire en salle blanche.',
    highlights: [
      'Graduation émaillée résistante au lavage',
      'Bec verseur renforcé anti-goutte',
      'Résiste aux chocs thermiques jusqu’à 500 °C',
    ],
    description:
      'Béchers de paillasse en borosilicate 3.3 pour préparation et chauffage, avec graduation approchée et zone de marquage dépolie.',
    keywords: ['becher', 'borosilicate', 'verrerie'],
  },

  // --- Équipements & centrifugeuses ---------------------------------------
  {
    ref: 'NL-CENT-4R-2025',
    name: 'Centrifugeuse réfrigérée de paillasse NovaSpin Pro 4R — 15 000 rpm',
    shortName: 'Centrifugeuse NovaSpin Pro 4R',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Centrifugeuses',
    packaging: 'Appareil + rotor 4 × 100 mL',
    unit: 'appareil',
    price: 18900,
    stockStatus: 'in-stock',
    stockQty: 12,
    rating: 4.9,
    reviewCount: 37,
    image: 'high-precision-refrigerated-benchtop-clinical-centrifuge-37.jpg',
    imageAlt:
      'Centrifugeuse clinique de paillasse réfrigérée de haute précision NovaSpin Pro 4R.',
    gallery: [
      { src: 'front-straight-angle-view-of-the-38.jpg', label: 'Vue de face' },
      { src: 'interior-top-down-angle-of-open-39.jpg', label: 'Rotor ouvert (godets)' },
      { src: 'close-up-macro-of-capacitive-digital-40.jpg', label: 'Console tactile' },
      { src: 'engineering-orthographic-technical-blueprint-showing-exact-41.jpg', label: 'Schéma coté (mm)' },
    ],
    leadTime: '5 jours ouvrés',
    highlights: [
      'Réfrigération de -20 °C à +40 °C, précision ±1 °C',
      'Écran capacitif et 30 programmes mémorisables',
      'Installation, qualification IQ/OQ et formation incluses',
    ],
    specs: [
      { label: 'Vitesse maximale', value: '15 000 rpm / 21 191 × g' },
      { label: 'Capacité', value: '4 × 100 mL ou 32 × 1,5 mL' },
      { label: 'Niveau sonore', value: '≤ 56 dB(A)' },
      { label: 'Dimensions', value: '470 × 610 × 340 mm' },
    ],
    description:
      "Centrifugeuse réfrigérée conçue pour les laboratoires d'analyses médicales et les plateformes de recherche à forte cadence. Livrée installée et qualifiée par nos ingénieurs, avec contrat de métrologie annuel en option.",
    keywords: ['centrifugeuse', 'refrigeree', 'novaspin', 'paillasse'],
    isNew: true,
  },
  {
    ref: 'EQ-CENT-15K',
    name: 'Centrifugeuse de paillasse ventilée 15 000 rpm avec rotor angulaire',
    shortName: 'Centrifugeuse ventilée 15 000 rpm',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Centrifugeuses',
    packaging: 'Appareil + rotor angulaire 24 × 1,5 mL',
    unit: 'appareil',
    price: 18900,
    stockStatus: 'low-stock',
    stockQty: 2,
    rating: 4.8,
    reviewCount: 14,
    image: 'centrifugeuse-numerique-de-paillasse-compacte-moderne-09.jpg',
    imageAlt:
      'Centrifugeuse numérique de paillasse compacte avec rotor angulaire fermé et écran LCD bleu.',
    leadTime: '7 jours ouvrés',
    highlights: [
      'Couvercle à verrouillage automatique et détection de balourd',
      'Accélération et freinage programmables sur 9 niveaux',
      'Compact : 32 cm de largeur seulement',
    ],
    specs: [
      { label: 'Vitesse maximale', value: '15 000 rpm / 21 380 × g' },
      { label: 'Capacité', value: '24 × 1,5 / 2,0 mL' },
    ],
    description:
      'Centrifugeuse compacte pour microtubes, adaptée aux paillasses encombrées et aux protocoles de routine en biologie clinique.',
    keywords: ['centrifugeuse', 'ventilee', 'microtube', 'paillasse'],
  },
  {
    ref: 'EQ-VORTEX-01',
    name: 'Agitateur vortex compact à vitesse réglable 300–3 000 rpm',
    shortName: 'Agitateur vortex compact',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Agitation',
    packaging: 'Appareil + coupelle caoutchouc',
    unit: 'appareil',
    price: 2400,
    stockStatus: 'in-stock',
    stockQty: 41,
    rating: 4.7,
    reviewCount: 63,
    image: 'agitateur-vortex-compact-de-laboratoire-avec-05.jpg',
    imageAlt:
      'Agitateur vortex compact de laboratoire avec coupelle en caoutchouc noir vibrant un tube à essai.',
    highlights: [
      'Modes continu et impulsion par pression du tube',
      'Base antidérapante lestée, aucun déplacement',
      'Coupelle interchangeable pour tubes et plaques',
    ],
    specs: [{ label: 'Plage de vitesse', value: '300 à 3 000 rpm' }],
    description:
      'Vortex de paillasse pour la remise en suspension rapide d’échantillons, silencieux et stable même à pleine vitesse.',
    keywords: ['vortex', 'agitateur', 'melangeur'],
    isPromo: true,
  },
  {
    ref: 'EQ-TMR-DIG-3C',
    name: 'Minuteur numérique de laboratoire 3 canaux avec aimant',
    shortName: 'Minuteur numérique 3 canaux',
    categoryId: 'equipements',
    subCategory: 'Accessoires de paillasse',
    packaging: 'Appareil + pile fournie',
    unit: 'unité',
    price: 240,
    stockStatus: 'in-stock',
    stockQty: 168,
    rating: 4.6,
    reviewCount: 88,
    image: 'triple-channel-professional-digital-laboratory-countdown-45.jpg',
    imageAlt:
      'Minuteur numérique professionnel de laboratoire à trois canaux avec grand affichage.',
    highlights: [
      'Trois comptes à rebours simultanés',
      'Fixation aimantée, clip et béquille',
      'Alarme sonore et visuelle différenciée',
    ],
    description:
      'Minuteur à trois voies pour suivre plusieurs incubations en parallèle sans perdre le fil des protocoles.',
    keywords: ['minuteur', 'timer', 'chronometre'],
  },
  {
    ref: 'MP-1000-PRO',
    name: 'Micropipette monocanal à volume variable 100–1000 µL autoclavable',
    shortName: 'Micropipette 100–1000 µL',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Micropipettes',
    packaging: 'Pipette + certificat + outil de calibration',
    unit: 'unité',
    price: 1450,
    stockStatus: 'in-stock',
    stockQty: 58,
    rating: 4.9,
    reviewCount: 128,
    image: 'micropipette-monocanal-scientifique-reglable-de-haute-07.jpg',
    imageAlt:
      'Micropipette monocanal scientifique réglable de haute précision 100 à 1000 microlitres.',
    highlights: [
      'Exactitude ±0,6%, répétabilité ±0,2%',
      'Entièrement autoclavable à 121 °C',
      'Certificat de calibration individuel conforme ISO 8655',
    ],
    specs: [
      { label: 'Plage de volume', value: '100 – 1 000 µL' },
      { label: 'Incrément', value: '1 µL' },
      { label: 'Norme', value: 'ISO 8655-2' },
    ],
    description:
      'Micropipette ergonomique à faible force de piston, conçue pour un usage intensif en analyses de routine. Recalibrable par nos ateliers de métrologie à Casablanca.',
    keywords: ['micropipette', 'pipette', '1000ul', 'monocanal', 'iso 8655'],
  },
  {
    ref: 'NL-PIP-8CH-0200',
    name: 'Micropipette multicanaux 8 voies 20–200 µL',
    shortName: 'Micropipette 8 canaux 20–200 µL',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Micropipettes',
    packaging: 'Pipette + certificat de calibration',
    unit: 'unité',
    price: 5900,
    stockStatus: 'in-stock',
    stockQty: 14,
    rating: 4.8,
    reviewCount: 26,
    image: 'multi-channel-8-channel-research-pipette-22.jpg',
    imageAlt:
      'Micropipette de recherche multicanaux à 8 voies dans un laboratoire immaculé.',
    highlights: [
      'Têtes rotatives à 360° pour plaques 96 puits',
      'Éjection simultanée à faible effort',
      'Contrôle individuel de chaque canal en usine',
    ],
    description:
      'Pipette 8 canaux pour le remplissage de microplaques en ELISA et PCR, avec espacement conforme aux standards SBS.',
    keywords: ['multicanaux', '8 canaux', 'elisa', 'microplaque'],
  },
  {
    ref: 'ELEC-FILL-0100',
    name: 'Pipeteur électronique sans fil pour pipettes sérologiques',
    shortName: 'Pipeteur électronique sans fil',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Micropipettes',
    packaging: 'Appareil + chargeur + support mural',
    unit: 'unité',
    price: 2950,
    stockStatus: 'in-stock',
    stockQty: 33,
    rating: 4.7,
    reviewCount: 49,
    image: 'modern-cordless-electronic-motorized-pipette-filler-50.jpg',
    imageAlt: 'Pipeteur électronique motorisé sans fil tenu de manière ergonomique.',
    highlights: [
      'Autonomie de 8 heures en usage continu',
      'Deux vitesses d’aspiration et de refoulement',
      'Filtre hydrophobe 0,45 µm remplaçable',
    ],
    description:
      'Pipeteur motorisé léger pour pipettes sérologiques de 1 à 100 mL, avec support de charge mural inclus.',
    keywords: ['pipeteur', 'electronique', 'serologique', 'sans fil'],
  },
  {
    ref: 'PACK-4PIP',
    name: 'Pack découverte 4 micropipettes + support carrousel',
    shortName: 'Pack 4 micropipettes + support',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Micropipettes',
    packaging: 'Coffret de 4 pipettes + carrousel',
    unit: 'pack',
    price: 5200,
    stockStatus: 'in-stock',
    stockQty: 18,
    rating: 4.8,
    reviewCount: 35,
    image: 'laboratory-pipetting-starter-pack-including-four-25.jpg',
    imageAlt:
      'Pack de démarrage de pipetage comprenant quatre micropipettes de volumes différents.',
    highlights: [
      'Volumes 2–20, 20–200, 100–1000 et 1000–5000 µL',
      'Économie de 18% par rapport à l’achat séparé',
      'Support carrousel 6 places offert',
    ],
    description:
      'Ensemble complet pour équiper un nouveau poste de paillasse, avec les quatre volumes les plus utilisés et leur support.',
    keywords: ['pack', 'micropipette', 'kit', 'demarrage'],
    isPromo: true,
  },
  {
    ref: 'DISP-BT-50ML',
    name: 'Distributeur sur flacon réglable 5–50 mL',
    shortName: 'Distributeur sur flacon 5–50 mL',
    categoryId: 'equipements',
    subCategory: 'Distribution',
    packaging: 'Distributeur + adaptateurs de filetage',
    unit: 'unité',
    price: 3400,
    stockStatus: 'in-stock',
    stockQty: 27,
    rating: 4.6,
    reviewCount: 21,
    image: 'laboratory-bottle-top-dispenser-mounted-on-26.jpg',
    imageAlt:
      'Distributeur de laboratoire monté sur un flacon de réactif en verre.',
    highlights: [
      'Piston et cylindre en verre borosilicate',
      'Recirculation intégrée sans perte de réactif',
      'Autoclavable entièrement monté',
    ],
    description:
      'Distributeur volumétrique pour la distribution répétitive de réactifs agressifs directement depuis le flacon d’origine.',
    keywords: ['distributeur', 'dispenser', 'flacon', 'burette'],
  },
  {
    ref: 'ACC-STAND-CAROU',
    name: 'Support carrousel rotatif pour 6 micropipettes',
    shortName: 'Support carrousel 6 pipettes',
    categoryId: 'equipements',
    subCategory: 'Accessoires de paillasse',
    packaging: 'Support unitaire à monter',
    unit: 'unité',
    price: 890,
    stockStatus: 'in-stock',
    stockQty: 64,
    rating: 4.7,
    reviewCount: 52,
    image: 'carousel-laboratory-pipette-desktop-stand-rack-28.jpg',
    imageAlt:
      'Support carrousel de bureau pour laboratoire tenant plusieurs micropipettes colorées.',
    highlights: [
      'Rotation fluide à 360° sur roulement',
      'Base lestée antibasculement',
      'Compatible toutes marques de pipettes',
    ],
    description:
      'Carrousel de paillasse permettant de garder six pipettes à portée de main sans encombrer le plan de travail.',
    keywords: ['support', 'carrousel', 'pipette', 'rangement'],
  },
  {
    ref: 'ROT-SW4-250',
    name: 'Rotor oscillant 4 × 250 mL pour NovaSpin Pro 4R',
    shortName: 'Rotor oscillant 4 × 250 mL',
    brand: 'LabEco Instruments',
    categoryId: 'equipements',
    subCategory: 'Rotors & accessoires',
    packaging: 'Rotor + 4 nacelles + joints',
    unit: 'unité',
    price: 6800,
    stockStatus: 'on-order',
    stockQty: 0,
    leadTime: '3 semaines',
    rating: 4.8,
    reviewCount: 9,
    image: 'interior-top-down-angle-of-open-39.jpg',
    imageAlt:
      'Vue de dessus de l’intérieur d’une centrifugeuse ouverte montrant un rotor oscillant 4 positions.',
    highlights: [
      'Nacelles étanches aux aérosols certifiées',
      'Compatible tubes 250 mL, 50 mL et plaques',
      'Traçabilité du nombre de cycles gravée',
    ],
    description:
      'Rotor oscillant de grande capacité pour la séparation de volumes importants sur la centrifugeuse NovaSpin Pro 4R.',
    keywords: ['rotor', 'oscillant', 'novaspin', 'accessoire'],
  },
  {
    ref: 'CS-RK-PP-50',
    name: 'Portoir autoclavable 50 places pour tubes coniques',
    shortName: 'Portoir 50 tubes autoclavable',
    categoryId: 'consommables',
    subCategory: 'Portoirs',
    packaging: 'Portoir unitaire',
    unit: 'unité',
    price: 320,
    stockStatus: 'in-stock',
    stockQty: 145,
    rating: 4.5,
    reviewCount: 66,
    image: 'autoclavable-blue-polypropylene-test-tube-rack-44.jpg',
    imageAlt:
      'Portoir à tubes en polypropylène bleu autoclavable contenant 50 tubes coniques.',
    highlights: [
      'Polypropylène autoclavable 121 °C',
      'Résiste aux solvants et aux acides dilués',
      'Empilable avec les portoirs de même gamme',
    ],
    description:
      'Portoir robuste pour l’organisation des tubes coniques en paillasse et leur passage à l’autoclave.',
    keywords: ['portoir', 'rack', 'tube', 'autoclavable'],
  },
  {
    ref: 'CS-OIL-LUB-100',
    name: 'Huile lubrifiante synthétique pour rotor 100 mL',
    shortName: 'Huile lubrifiante rotor 100 mL',
    categoryId: 'equipements',
    subCategory: 'Rotors & accessoires',
    packaging: 'Flacon 100 mL à embout précis',
    unit: 'flacon',
    price: 420,
    stockStatus: 'in-stock',
    stockQty: 89,
    rating: 4.4,
    reviewCount: 12,
    image: 'high-performance-synthetic-rotor-lubricant-oil-43.jpg',
    imageAlt:
      'Flacon de 100 ml d’huile lubrifiante synthétique haute performance pour rotor.',
    highlights: [
      'Recommandée pour la maintenance semestrielle',
      'Embout de précision anti-débordement',
      'Compatible joints élastomères et nacelles',
    ],
    description:
      'Lubrifiant préconisé par le constructeur pour l’entretien des axes de nacelles et des joints de rotor.',
    keywords: ['huile', 'lubrifiant', 'maintenance', 'rotor'],
  },

  // --- Sécurité & EPI ------------------------------------------------------
  {
    ref: 'EPI-GLV-100B',
    name: 'Boîte de 100 gants nitrile bleu non poudrés • Norme EN 455',
    shortName: 'Gants nitrile bleu (100)',
    categoryId: 'securite',
    subCategory: 'Gants',
    packaging: 'Boîte distributrice de 100 gants',
    unit: 'boîte',
    price: 85,
    stockStatus: 'in-stock',
    stockQty: 1240,
    rating: 4.9,
    reviewCount: 112,
    image: 'boite-distributrice-de-100-gants-d-10.jpg',
    imageAlt:
      "Boîte distributrice de 100 gants d'examen en nitrile bleu texturé sans poudre, certifiés EN 374.",
    highlights: [
      'Texturés au bout des doigts pour la préhension',
      'Sans poudre ni latex, hypoallergéniques',
      'Conformes EN 455 et EN 374 contact alimentaire',
    ],
    specs: [{ label: 'Tailles disponibles', value: 'XS à XL' }],
    description:
      'Gants d’examen en nitrile pour manipulation courante, conformes aux exigences des laboratoires d’analyses médicales.',
    keywords: ['gants', 'nitrile', 'epi', 'en455', 'sans poudre'],
  },
  {
    ref: 'EPI-GLV-CHEM',
    name: 'Gants nitrile résistance chimique renforcée EN 374 (50)',
    shortName: 'Gants nitrile EN 374 (50)',
    categoryId: 'securite',
    subCategory: 'Gants',
    packaging: 'Boîte de 50 gants',
    unit: 'boîte',
    price: 145,
    stockStatus: 'in-stock',
    stockQty: 386,
    rating: 4.8,
    reviewCount: 74,
    image: 'box-of-blue-chemical-resistant-sterile-34.jpg',
    imageAlt:
      'Boîte de gants de laboratoire en nitrile bleu stériles résistants aux produits chimiques.',
    highlights: [
      'Épaisseur 0,12 mm, manchette longue 300 mm',
      'Testés selon EN 374-1 type A',
      'Adaptés à la manipulation des solvants',
    ],
    description:
      'Gants épais à manchette longue pour la manipulation de solvants et d’acides sous sorbonne.',
    keywords: ['gants', 'chimique', 'en374', 'solvant', 'epi'],
  },
  {
    ref: 'SEC-DISP-4R',
    name: 'Distributeur mural acrylique 4 rangées pour boîtes de gants',
    shortName: 'Distributeur mural 4 rangées',
    categoryId: 'securite',
    subCategory: 'Organisation & rangement',
    packaging: 'Distributeur + visserie',
    unit: 'unité',
    price: 560,
    stockStatus: 'in-stock',
    stockQty: 47,
    rating: 4.5,
    reviewCount: 18,
    image: 'clear-acrylic-transparent-wall-mount-dispenser-51.jpg',
    imageAlt:
      'Distributeur mural transparent en acrylique tenant quatre rangées de boîtes colorées.',
    highlights: [
      'Acrylique transparent, contrôle visuel du niveau',
      'Nettoyage à l’alcool sans opacification',
      'Fixation murale ou pose libre',
    ],
    description:
      'Distributeur transparent pour organiser gants et consommables au plus près du poste de travail.',
    keywords: ['distributeur', 'mural', 'gants', 'rangement'],
  },

  // --- Sciences de la vie --------------------------------------------------
  {
    ref: 'LS-MMX-PCR',
    name: 'Master Mix qPCR 2× SYBR Green — 1 mL (200 réactions)',
    shortName: 'Master Mix qPCR 2× (200 rxn)',
    brand: 'NovaBio',
    categoryId: 'life-science',
    subCategory: 'PCR & qPCR',
    packaging: 'Flacon 1 mL sous chaîne du froid',
    unit: 'flacon',
    price: 3250,
    stockStatus: 'low-stock',
    stockQty: 6,
    coldChain: '-20 °C',
    leadTime: '72h sous carboglace',
    rating: 4.9,
    reviewCount: 23,
    image: 'chilled-diagnostic-enzymatic-master-mix-reagent-15.jpg',
    imageAlt:
      'Flacon de master mix enzymatique de diagnostic conservé au froid sur portoir bleu.',
    highlights: [
      'Expédié sous carboglace avec relevé de température',
      'Hot-start pour une spécificité maximale',
      'Validé sur les principaux thermocycleurs du marché',
    ],
    description:
      'Mélange prêt à l’emploi pour qPCR en chimie SYBR Green, livré sous chaîne du froid contrôlée avec relevé joint à la livraison.',
    keywords: ['pcr', 'qpcr', 'master mix', 'sybr', 'biologie moleculaire'],
  },
  {
    ref: 'LS-KIT-DNA',
    name: "Kit d'extraction d'ADN génomique sur colonne (50 préparations)",
    shortName: "Kit extraction ADN (50 prép.)",
    brand: 'NovaBio',
    categoryId: 'life-science',
    subCategory: 'Extraction & purification',
    packaging: 'Coffret 50 préparations',
    unit: 'coffret',
    price: 2800,
    stockStatus: 'in-stock',
    stockQty: 29,
    coldChain: '2–8 °C',
    rating: 4.8,
    reviewCount: 31,
    image: 'microtubes-and-cryogenic-biological-reagent-kits-19.jpg',
    imageAlt:
      'Microtubes et kits de réactifs biologiques cryogéniques avec bouchons à code couleur.',
    highlights: [
      'Rendement élevé en 30 minutes sans phénol',
      'ADN de pureté A260/280 comprise entre 1,8 et 2,0',
      'Marquage CE-IVD pour usage diagnostique',
    ],
    description:
      'Kit sur colonne de silice pour extraire l’ADN génomique de sang total, de cultures cellulaires et de tissus.',
    keywords: ['extraction', 'adn', 'kit', 'ce-ivd', 'purification'],
  },

  // --- Mobilier technique --------------------------------------------------
  {
    ref: 'MOB-PAIL-180',
    name: 'Paillasse technique 1 800 mm revêtement résine Trespa TopLab',
    shortName: 'Paillasse Trespa 1 800 mm',
    categoryId: 'mobilier',
    subCategory: 'Paillasses',
    packaging: 'Module livré et posé',
    unit: 'module',
    price: 14200,
    stockStatus: 'on-order',
    stockQty: 0,
    leadTime: '4 à 6 semaines',
    rating: 4.7,
    reviewCount: 8,
    image: 'modern-moroccan-automated-biological-laboratory-cleanroom-29.jpg',
    imageAlt:
      'Laboratoire de biologie automatisé moderne au Maroc avec paillasses et équipements cliniques.',
    highlights: [
      'Plan de travail résine compacte 20 mm',
      "Étude d'implantation et pose par nos équipes",
      'Réseaux gaz, eau et électricité intégrés',
    ],
    description:
      'Module de paillasse sur mesure avec piètement métallique époxy et plan de travail Trespa TopLab, livré posé et raccordé.',
    keywords: ['paillasse', 'mobilier', 'trespa', 'amenagement'],
  },
];

export const PRODUCTS: Product[] = RAW_PRODUCTS.map(buildProduct);

/** Produits mis en avant dans le bloc « Sélection du moment » de l'accueil. */
export const FEATURED_REFS = ['MP-1000-PRO', 'CHEM-ACN-025', 'EQ-CENT-15K', 'EPI-GLV-100B'];
