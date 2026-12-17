// Barre de progression en haut de l'écran pendant le chargement d'une page. Elle démarre dès le
// clic (lien, formulaire, filtre, Actualiser), avance tant que le serveur n'a pas répondu, puis se
// termine sur la nouvelle page. Visible 1 seconde au minimum, plus si la connexion est lente ; elle
// ne retarde rien et ne bloque aucun clic.
(function () {
  var KEY = 'page-progress-start';
  var MIN_MS = 1000;
  var bar = document.createElement('div');
  bar.className = 'page-progress';
  bar.setAttribute('role', 'progressbar');
  bar.setAttribute('aria-label', 'Chargement de la page');
  bar.hidden = true;
  // Script chargé en tête de page (async) : <body> n'existe pas forcément encore.
  document.documentElement.appendChild(bar);
  var frame = null;
  var downloading = false;

  // Avance vite au début puis de plus en plus lentement, sans jamais atteindre le bout avant la
  // réponse du serveur (environ 60 % à 1 s, 90 % au plus).
  function run(startedAt) {
    cancelAnimationFrame(frame);
    bar.hidden = false;
    bar.classList.remove('is-done');
    (function step() {
      var t = (Date.now() - startedAt) / 1000;
      bar.style.transform = 'scaleX(' + (0.9 * (1 - Math.exp(-1.1 * t))).toFixed(4) + ')';
      frame = requestAnimationFrame(step);
    })();
  }

  function finish() {
    cancelAnimationFrame(frame);
    bar.classList.add('is-done');
    bar.style.transform = 'scaleX(1)';
    setTimeout(function () {
      bar.hidden = true;
      bar.classList.remove('is-done');
      bar.style.transform = 'scaleX(0)';
    }, 300);
  }

  // Un export (CSV, Excel) ne change pas de page : la barre n'aurait jamais de fin.
  document.addEventListener('click', function (e) {
    var link = e.target.closest && e.target.closest('a[href]');
    downloading = !!link && (link.hasAttribute('download') || /\.(csv|xlsx|pdf|apk)$/i.test(link.pathname));
    if (downloading) setTimeout(function () { downloading = false; }, 1000);
  }, true);

  window.addEventListener('beforeunload', function () {
    if (downloading) return;
    var now = Date.now();
    try { sessionStorage.setItem(KEY, String(now)); } catch (e) { /* la barre repart de zéro */ }
    run(now);
  });

  // Page arrivée : on reprend la barre où elle en était et on la termine une fois tout chargé.
  var startedAt = Date.now();
  try {
    var saved = Number(sessionStorage.getItem(KEY));
    sessionStorage.removeItem(KEY);
    if (saved && saved <= startedAt && startedAt - saved < 120000) startedAt = saved;
  } catch (e) { /* stockage indisponible */ }
  run(startedAt);
  var ended = false;
  function end() {
    if (ended) return;
    ended = true;
    setTimeout(finish, Math.max(0, MIN_MS - 300 - (Date.now() - startedAt)));
  }
  if (document.readyState === 'complete') end();
  else window.addEventListener('load', end);
  setTimeout(end, 10000); // une ressource externe (carte, police) bloquée ne la laisse pas tourner

  // Retour arrière : la page ressort de la mémoire du navigateur avec sa barre en marche.
  window.addEventListener('pageshow', function (e) { if (e.persisted) finish(); });
})();
