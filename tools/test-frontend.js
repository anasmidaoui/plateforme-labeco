/**
 * Test de bout en bout du front : détecte les icônes non rendues, les images
 * cassées et les erreurs console, sur toutes les routes.
 *
 * Heuristique des icônes : un glyphe Material Symbols occupe environ une
 * cadratin de large (~16-24 px). Si la ligature n'est pas appliquée, le
 * navigateur affiche le nom en clair (« local_shipping ») et la largeur
 * explose. Au-delà de 45 px, on considère l'icône cassée.
 *
 *   node tools/test-frontend.js [boutique] [console]
 *
 * Deux sites : la boutique (8080 par défaut) et la console d'administration
 * (8090 par défaut), chacun à sa propre adresse.
 */
const { chromium } = require('playwright');

const BASE = process.argv[2] || 'http://localhost:8080';
const CONSOLE = process.argv[3] || 'http://localhost:8090';
const OFFLINE_FONTS = process.env.OFFLINE_FONTS === '1';

const ROUTES = [
  ['accueil', '/'],
  ['divisions', '/divisions'],
  ['catalogue', '/catalogue'],
  ['recherche', '/recherche?q=acetonitrile'],
  ['produit', null],   // resolu a l'execution depuis l'API : voir plus bas
  ['panier', '/panier'],
  ['devis', '/devis'],
  ['commande', '/commande'],
  ['connexion', '/connexion'],
  ['inscription', '/inscription'],
  ['mot-de-passe', '/mot-de-passe-oublie'],
  // Sans jeton : la page affiche « Lien incomplet », sans appel au serveur.
  ['nouveau-mdp', '/mot-de-passe/nouveau'],
  ['compte', '/compte'],
  // La console est un autre site : adresse complète.
  ['console', `${CONSOLE}/connexion`],
  // Assistance et pages d'information du pied de page.
  ['contact', '/contact?sujet=sav'],
  ['a-propos', '/a-propos'],
  ['partenaires', '/partenaires'],
  ['accreditations', '/accreditations'],
  ['depots', '/depots'],
  ['recrutement', '/recrutement'],
  ['mentions', '/mentions-legales'],
  ['cgv', '/cgv'],
  ['transport-adr', '/transport-matieres-dangereuses'],
  ['confidentialite', '/confidentialite'],
];

const ICON_MAX_WIDTH = 45;

(async () => {
  const browser = await chromium.launch({ channel: 'chrome' });
  const context = await browser.newContext({ viewport: { width: 1440, height: 1000 } });

  if (OFFLINE_FONTS) {
    // Reproduit le cas « Google Fonts injoignable ».
    await context.route(/fonts\.(googleapis|gstatic)\.com/, (r) => r.abort());
  }

  // La fiche produit est testee sur un slug REEL, pris dans l'API : un slug
  // code en dur devient faux des que le catalogue change.
  let productPath = '/produit/inexistant';
  try {
    const probe = await context.newPage();
    const res = await probe.request.get(`${BASE}/api/catalog/products?size=1`);
    const body = await res.json();
    if (body.items && body.items[0]) productPath = `/produit/${body.items[0].slug}`;
    await probe.close();
  } catch {
    /* API indisponible : la route produit sera signalee en 404, ce qui est juste */
  }

  const report = [];

  for (const [name, rawPath] of ROUTES) {
    const path = rawPath === null ? productPath : rawPath;
    const page = await context.newPage();
    const consoleErrors = [];
    page.on('pageerror', (e) => consoleErrors.push('JS: ' + e.message));
    page.on('console', (m) => {
      if (m.type() === 'error') consoleErrors.push('CONSOLE: ' + m.text().slice(0, 120));
    });
    const failedRequests = [];
    page.on('response', (r) => {
      if (r.status() >= 400) failedRequests.push(`${r.status()} ${r.url().replace(BASE, '').replace(CONSOLE, '')}`);
    });

    await page.goto(path.startsWith('http') ? path : BASE + path, { waitUntil: 'networkidle', timeout: 45000 });
    // Laisse la police s'appliquer (font-display: block).
    await page.waitForTimeout(1200);

    const result = await page.evaluate((maxW) => {
      const fontReady = document.fonts.check('24px "Material Symbols Outlined"');

      const broken = [];
      document.querySelectorAll('.material-symbols-outlined').forEach((el) => {
        const box = el.getBoundingClientRect();
        // Un élément masqué a une largeur nulle : on l'ignore.
        if (box.width === 0 && box.height === 0) return;

        // On mesure le TEXTE et non la boîte : dans un conteneur flex-col,
        // le span s'étire sur toute la largeur alors que le glyphe reste
        // petit — mesurer la boîte donnait de faux positifs.
        const range = document.createRange();
        range.selectNodeContents(el);
        const textWidth = range.getBoundingClientRect().width;
        range.detach();

        if (textWidth > maxW) {
          broken.push({
            text: (el.textContent || '').trim().slice(0, 30),
            width: Math.round(textWidth),
          });
        }
      });

      const brokenImages = [];
      document.querySelectorAll('img').forEach((img) => {
        if (img.complete && img.naturalWidth === 0) {
          brokenImages.push(img.getAttribute('src'));
        }
      });

      return { fontReady, broken, brokenImages };
    }, ICON_MAX_WIDTH);

    report.push({ name, path, ...result, consoleErrors, failedRequests });
    await page.close();
  }

  await browser.close();

  // --- Restitution ---------------------------------------------------------
  let problems = 0;
  console.log(`\nCible : ${BASE} et ${CONSOLE}${OFFLINE_FONTS ? '   (Google Fonts bloque)' : ''}\n`);
  console.log('route            police  icones-cassees  images-cassees  erreurs  req-4xx');
  console.log('-'.repeat(78));

  for (const r of report) {
    const bad = r.broken.length + r.brokenImages.length + r.consoleErrors.length + r.failedRequests.length;
    problems += bad;
    console.log(
      `${r.name.padEnd(16)} ${(r.fontReady ? 'OK' : 'NON').padEnd(7)} ` +
      `${String(r.broken.length).padEnd(15)} ${String(r.brokenImages.length).padEnd(15)} ` +
      `${String(r.consoleErrors.length).padEnd(8)} ${r.failedRequests.length}`);
  }

  console.log('\n--- detail ---');
  for (const r of report) {
    const lines = [];
    if (r.broken.length) {
      const sample = r.broken.slice(0, 8).map((b) => `${b.text}(${b.width}px)`).join(', ');
      lines.push(`  icones non rendues : ${sample}${r.broken.length > 8 ? ' …' : ''}`);
    }
    if (r.brokenImages.length) lines.push(`  images cassees : ${r.brokenImages.slice(0, 4).join(', ')}`);
    for (const e of r.consoleErrors.slice(0, 4)) lines.push(`  ${e}`);
    for (const f of r.failedRequests.slice(0, 4)) lines.push(`  requete ${f}`);
    if (lines.length) {
      console.log(`\n[${r.name}]`);
      lines.forEach((l) => console.log(l));
    }
  }

  console.log(`\nTotal des problemes : ${problems}`);
  process.exit(problems > 0 ? 1 : 0);
})().catch((e) => {
  console.error('ECHEC:', e.message);
  process.exit(2);
});
