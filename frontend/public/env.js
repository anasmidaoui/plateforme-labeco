// Adresses des deux sites en développement (ng serve) : boutique sur 4200,
// console sur 4201. En conteneur, nginx sert à la place un /env.js généré
// d'après SHOP_URL et CONSOLE_URL (voir nginx/labeco-shop.conf et nginx/bin/labeco-sites.sh).
window.LABECO_SITES = {
  boutique: 'http://localhost:4200',
  console: 'http://localhost:4201',
};
