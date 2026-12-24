// Finitions de l'interface : compteurs qui défilent jusqu'à leur valeur, lignes de tableau en
// cascade, disparition douce des messages de succès. Rien n'est indispensable : sans ce script, la
// page reste complète et lisible. Respecte « réduire les animations » du système.
(function () {
  var calme = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  var nf = new Intl.NumberFormat('fr-FR');

  function compter(el) {
    var brut = el.textContent.trim();
    if (!/^\d[\d\s\u00a0\u202f]*$/.test(brut)) return;
    var cible = parseInt(brut.replace(/\D/g, ''), 10);
    if (!cible || cible > 100000000) return;
    var debut = null, duree = Math.min(1200, 500 + cible * 6);
    function pas(t) {
      if (debut === null) debut = t;
      var p = Math.min(1, (t - debut) / duree);
      var e = 1 - Math.pow(1 - p, 3);
      el.textContent = nf.format(Math.round(cible * e)).replace(/\u202f/g, ' ');
      if (p < 1) requestAnimationFrame(pas);
      else el.textContent = brut;
    }
    el.textContent = '0';
    requestAnimationFrame(pas);
  }

  function init() {
    if (!calme) {
      // Seulement le premier nombre de chaque indicateur (pas les « 2 / 18 » composés en plusieurs spans).
      document.querySelectorAll('.acc-kpi-value, .stat-value, .hero-value').forEach(function (v) {
        var cible = v.children.length === 0 ? v : v.querySelector(':scope > span:first-child:not(:has(*))');
        if (cible) compter(cible);
      });
      document.querySelectorAll('.households-table tbody').forEach(function (tb) {
        Array.prototype.slice.call(tb.rows, 0, 30).forEach(function (tr, i) { tr.style.setProperty('--row', i); });
      });
    }
    document.querySelectorAll('.agents-messages .alert-success').forEach(function (a) {
      setTimeout(function () {
        a.classList.add('is-leaving');
        setTimeout(function () { a.remove(); }, 450);
      }, 7000);
    });
  }

  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();

// Lien vers une ancre (ex. tuiles des Foyers → #menages) : la carte se charge après coup et
// décale la page ; on revient sur l'ancre une fois tout chargé.
window.addEventListener('load', function () {
  if (!location.hash || location.hash.length < 2) return;
  var cible = document.getElementById(decodeURIComponent(location.hash.slice(1)));
  if (cible) setTimeout(function () { cible.scrollIntoView({ block: 'start' }); }, 150);
});
