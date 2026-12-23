// Nombres abrégés des grands blocs : 950 ; 1,2 K ; 25,4 K ; 1 M ; 1,2 M ; 100 M ; 1,5 Md.
// Même règle que Nombres.compact() côté serveur (animation des grands chiffres).
window.formatCompact = function (n) {
  var units = [[1e9, 'Md'], [1e6, 'M'], [1e3, 'K']];
  var a = Math.abs(n);
  for (var i = 0; i < units.length; i++) {
    if (a >= units[i][0]) {
      var v = n / units[i][0];
      v = Math.abs(v) >= 100 ? Math.round(v) : Math.round(v * 10) / 10;
      if (i > 0 && Math.abs(v) >= 1000) return window.formatCompact((n < 0 ? -1 : 1) * units[i - 1][0]);
      return String(v).replace('.', ',') + ' ' + units[i][1];
    }
  }
  return Math.round(n).toLocaleString('fr-FR');
};

// Toasts succès/erreur (.agents-messages .alert) : disparaissent tout seuls après quelques
// secondes, tous sans exception (y compris celui qui donne le mot de passe d'un compte créé :
// il reste consultable dans "Gérer" tant que la personne ne l'a pas changé). Durée selon la
// longueur du texte (4 à 12 s) pour laisser le temps de lire ; le survol de la souris met le
// compte à rebours en pause, un clic ferme le toast tout de suite. Les avis d'état
// (.alert-persistent, ex. fiche de repérage retirée) restent ; les rappels (.alert-reminder)
// sont traités juste après.
document.querySelectorAll('.agents-messages .alert:not(.alert-persistent):not(.alert-reminder)').forEach(function (el, i) {
  var delay = Math.min(12000, Math.max(4000, 2500 + el.textContent.trim().length * 40)) + i * 300;
  var timer = null;
  var closed = false;
  function close() {
    if (closed) return;
    closed = true;
    clearTimeout(timer);
    el.classList.add('alert-fade-out');
    el.addEventListener('transitionend', function () { el.remove(); }, { once: true });
    setTimeout(function () { el.remove(); }, 600); // au cas où la transition ne se déclenche pas
  }
  timer = setTimeout(close, delay);
  el.title = 'Cliquer pour fermer';
  el.style.cursor = 'pointer';
  el.addEventListener('click', close);
  el.addEventListener('mouseenter', function () { clearTimeout(timer); });
  el.addEventListener('mouseleave', function () { if (!closed) timer = setTimeout(close, 2500); });
});

// Rappels (.alert-reminder, ex. fiche de repérage incomplète) : visibles quelques secondes, puis
// masqués, et réaffichés toutes les minutes tant que la page reste ouverte — le rappel ne fige
// pas l'écran, mais ne se fait pas oublier non plus.
(function () {
  var VISIBLE_MS = 6000;
  var REPEAT_MS = 60000;

  document.querySelectorAll('.agents-messages .alert.alert-reminder').forEach(function (el) {
    function hide() {
      el.classList.add('alert-fade-out');
      setTimeout(function () { el.hidden = true; }, 400);
      setTimeout(show, REPEAT_MS);
    }

    function show() {
      el.classList.remove('alert-fade-out');
      el.hidden = false;
      // Relance l'animation d'entrée (toast-in) à chaque réapparition.
      el.style.animation = 'none';
      void el.offsetWidth;
      el.style.animation = '';
      setTimeout(hide, VISIBLE_MS);
    }

    setTimeout(hide, VISIBLE_MS);
  });
})();

// Cloche de notification (dashboard.html, #pending-notif-bell) : le badge affiche toujours le
// nombre réel de ménages incomplets en attente (data-pending-count, calculé côté serveur à
// chaque chargement de la page) tant qu'il y en a au moins un. Au clic, ouvre un petit menu
// (#pending-notif-popover, même principe que les menus de suggestions .combo-menu) avec ce
// nombre et un bouton "Consulter" qui mène au tableau filtré — pas de navigation directe au clic
// sur la cloche elle-même.
(function () {
  var bell = document.getElementById('pending-notif-bell');
  var badge = document.getElementById('pending-notif-badge');
  var popover = document.getElementById('pending-notif-popover');
  if (!bell || !badge) return;

  var count = parseInt(bell.dataset.pendingCount || '0', 10);
  if (count > 0) {
    badge.hidden = false;
    badge.textContent = count > 99 ? '99+' : String(count);
  }

  if (!popover) return;

  function closePopover() {
    popover.hidden = true;
    bell.setAttribute('aria-expanded', 'false');
  }

  bell.addEventListener('click', function (e) {
    e.stopPropagation();
    var willOpen = popover.hidden;
    popover.hidden = !willOpen;
    bell.setAttribute('aria-expanded', String(willOpen));
  });

  // Ferme le menu en cliquant ailleurs, ou avec Échap — comportement standard d'un popover.
  document.addEventListener('click', function (e) {
    if (!popover.hidden && !popover.contains(e.target)) closePopover();
  });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') closePopover();
  });
})();

// Confirmation stylée avant une action sensible (ex: retirer/restaurer un ménage) —
// remplace window.confirm() par une vraie modale. Se déclenche sur tout
// <form class="js-confirm-form">, y compris ceux ajoutés dynamiquement (recherche en direct),
// grâce à la délégation d'événement. Le titre, le libellé du bouton et son détail viennent des
// attributs data-confirm-title / data-confirm-label / data-confirm-detail du formulaire (avec
// des valeurs par défaut pour le retrait d'un ménage, cas historique) ; data-confirm-variant ('danger' par
// défaut, ou 'success') choisit la couleur du bouton de confirmation.
(function () {
  var modal = document.getElementById('confirm-modal');
  if (!modal) return;

  var titleEl = modal.querySelector('.confirm-title');
  var messageEl = modal.querySelector('.confirm-message');
  var cancelBtn = modal.querySelector('.confirm-cancel');
  var okBtn = modal.querySelector('.confirm-ok');
  var pendingForm = null;

  function open(form) {
    pendingForm = form;
    titleEl.textContent = form.dataset.confirmTitle || 'Voulez-vous retirer ce ménage ?';
    messageEl.textContent = form.dataset.confirmDetail || '';
    okBtn.textContent = form.dataset.confirmLabel || 'Retirer';
    var success = form.dataset.confirmVariant === 'success';
    okBtn.classList.toggle('btn-success', success);
    okBtn.classList.toggle('btn-danger', !success);
    modal.hidden = false;
    okBtn.focus();
  }

  function close() {
    modal.hidden = true;
    pendingForm = null;
  }

  document.addEventListener('submit', function (e) {
    var form = e.target.closest('.js-confirm-form');
    if (!form || form.dataset.confirmed === 'true') return;
    e.preventDefault();
    open(form);
  });

  cancelBtn.addEventListener('click', close);
  modal.addEventListener('click', function (e) {
    if (e.target === modal) close();
  });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape' && !modal.hidden) close();
  });

  okBtn.addEventListener('click', function () {
    if (!pendingForm) return;
    pendingForm.dataset.confirmed = 'true';
    modal.hidden = true;
    pendingForm.submit();
  });
})();

// Bascule affiché/masqué pour tout champ mot de passe précédé d'un bouton .toggle-password
document.addEventListener('click', function (e) {
  const btn = e.target.closest('.toggle-password');
  if (!btn) return;
  const input = btn.previousElementSibling;
  if (!input || (input.type !== 'password' && input.type !== 'text')) return;
  const showing = input.type === 'text';
  input.type = showing ? 'password' : 'text';
  btn.textContent = showing ? '👁' : '🙈';
  btn.setAttribute('aria-label', showing ? 'Afficher le mot de passe' : 'Masquer le mot de passe');
});

// Rechargement sans retour en haut de page : la position de défilement est mémorisée en
// quittant une page et rétablie si l'on revient sur la même page (filtre, pagination,
// recherche validée, retour après enregistrement ou retrait d'un ménage...).
(function () {
  var KEY = 'dashboard-scroll';
  window.addEventListener('pagehide', function () {
    try {
      sessionStorage.setItem(KEY, JSON.stringify({ path: location.pathname, y: window.scrollY }));
    } catch (e) { /* stockage indisponible : on garde le comportement par défaut */ }
  });
  var saved = null;
  try {
    saved = JSON.parse(sessionStorage.getItem(KEY) || 'null');
    sessionStorage.removeItem(KEY);
  } catch (e) { saved = null; }
  if (saved && saved.path === location.pathname && saved.y > 0) {
    if ('scrollRestoration' in history) history.scrollRestoration = 'manual';
    var restore = function () { window.scrollTo(0, saved.y); };
    restore();
    // La carte et le graphique changent la hauteur de la page en se dessinant.
    window.addEventListener('load', restore);
  }
})();

// Recherche au fil de la saisie (form.js-live-search) : dès la première lettre, la page est relue
// avec les mêmes filtres et seules les lignes, le total et la pagination du tableau sont remplacés —
// le curseur reste dans le champ. L'adresse suit, pour qu'un rechargement garde la recherche.
(function () {
  document.querySelectorAll('form.js-live-search').forEach(function (form) {
    var input = form.querySelector('input[name="search"]');
    // Carte du tableau : .table-card (listes du tableau de bord) ou .js-live-card (page Statistiques).
    var card = form.closest('.table-card, .js-live-card');
    if (!input || !card) return;
    var timer = null;
    var pending = null;

    function swap(selector, fresh) {
      var oldEl = card.querySelector(selector);
      var newEl = fresh.querySelector(selector);
      if (oldEl && newEl) oldEl.replaceWith(newEl);
      else if (oldEl) oldEl.remove();
      else if (newEl) card.appendChild(newEl);
    }

    function run() {
      var params = new URLSearchParams();
      new FormData(form).forEach(function (value, key) {
        value = String(value).trim();
        if (value) params.set(key, value);
      });
      var query = params.toString();
      var url = new URL(form.action).pathname + (query ? '?' + query : '');
      if (pending) pending.abort();
      pending = new AbortController();
      var current = pending;
      card.classList.add('is-searching'); // retour visible tout de suite, même si le réseau est lent
      fetch(url, { signal: pending.signal, credentials: 'same-origin' })
        .then(function (res) {
          if (!res.ok) throw new Error('HTTP ' + res.status);
          return res.text();
        })
        .then(function (text) {
          var doc = new DOMParser().parseFromString(text, 'text/html');
          var freshForm = doc.querySelector('form.js-live-search');
          if (!freshForm) { location.href = url; return; } // session expirée : page de connexion
          var fresh = freshForm.closest('.table-card, .js-live-card');
          swap('tbody', fresh);
          swap('.table-card-count', fresh);
          swap('.table-card-footer', fresh);
          history.replaceState(history.state, '', url);
        })
        .catch(function () { /* réseau coupé ou saisie suivante : Entrée recharge la page */ })
        .finally(function () { if (pending === current) card.classList.remove('is-searching'); });
    }

    input.addEventListener('input', function () {
      clearTimeout(timer);
      timer = setTimeout(run, 120);
    });
  });
})();

// Enregistrement dès le choix dans la liste (select.js-autosave, ex. responsable d'un compte).
document.addEventListener('change', function (e) {
  var select = e.target.closest && e.target.closest('select.js-autosave');
  if (!select || !select.form) return;
  select.form.requestSubmit();
  select.disabled = true; // après l'envoi : évite un double enregistrement
});

// Bouton « Actualiser » ajouté en tête de la barre du haut de chaque page du tableau de bord (pas
// d'actualisation automatique) : recharge la page en gardant la position de défilement (cf.
// ci-dessus). Si un formulaire a été modifié sans être envoyé, on demande confirmation avant de
// perdre la saisie. L'heure du dernier chargement s'affiche au survol.
(function () {
  var nav = document.querySelector('.topbar-nav');
  if (!nav || nav.querySelector('.refresh-btn')) return;

  var dirty = false;
  document.addEventListener('input', function (e) {
    var form = e.target && e.target.closest && e.target.closest('form');
    if (form && form.method !== 'get') dirty = true; // une recherche n'est pas une saisie à perdre
  }, true);
  document.addEventListener('submit', function () { dirty = false; }, true);

  var loadedAt = new Date();
  var pad = function (n) { return String(n).padStart(2, '0'); };

  var btn = document.createElement('button');
  btn.type = 'button';
  btn.className = 'refresh-btn';
  btn.setAttribute('aria-label', 'Actualiser la page');
  btn.title = 'Actualiser — données chargées à ' + pad(loadedAt.getHours()) + ':' + pad(loadedAt.getMinutes());
  btn.innerHTML = '<svg viewBox="0 0 20 20" fill="none" aria-hidden="true">'
    + '<path d="M16.5 10a6.5 6.5 0 1 1-1.9-4.6" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/>'
    + '<path d="M16.8 3.2v3.6h-3.6" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/>'
    + '</svg><span>Actualiser</span>';
  btn.addEventListener('click', function () {
    if (dirty && !window.confirm('Des modifications non enregistrées seront perdues. Actualiser quand même ?')) return;
    btn.classList.add('is-loading');
    btn.disabled = true;
    location.reload();
  });
  nav.insertBefore(btn, nav.firstChild);
})();

// Formulaire de modification d'un ménage : le nombre de membres (chef compris, obligatoire)
// limite les fiches membres qu'on peut ajouter à (nombre - 1). Au-delà, on demande de modifier
// d'abord ce nombre. Les fiches ajoutées peuvent rester vides.
(function () {
  function rows(form) {
    return Array.prototype.slice.call(form.querySelectorAll('.js-members-table tbody tr'));
  }

  // Les champs sont nommés membres[i].xxx : on renumérote après chaque retrait pour que les
  // indices restent contigus.
  function renumber(form) {
    rows(form).forEach(function (row, i) {
      row.querySelectorAll('[name^="membres["]').forEach(function (field) {
        field.name = field.name.replace(/^membres\[\d+\]/, 'membres[' + i + ']');
        if (field.id) field.id = field.name.replace(/[\[\].]/g, '');
      });
    });
  }

  function addRow(form) {
    var template = form.querySelector('.js-member-row-template');
    var tbody = form.querySelector('.js-members-table tbody');
    tbody.insertAdjacentHTML('beforeend', template.innerHTML.replace(/__INDEX__/g, String(rows(form).length)));
  }

  function showLimit(form, message) {
    var el = form.querySelector('.js-member-limit');
    if (!el) return;
    el.textContent = message || '';
    el.hidden = !message;
  }

  // Aucun plafond sur le nombre de membres : seule borne, le nombre déclaré par l'agent/l'admin
  // en haut du formulaire (chef compris) — ça reste une vérification de cohérence des données,
  // pas une limite du nombre de personnes qu'un ménage peut compter.
  function tryAddMember(form) {
    var total = parseInt(form.querySelector('.js-nombre-membres').value, 10);
    if (!(total >= 1)) {
      showLimit(form, 'Saisissez d\'abord le nombre de membres du ménage (chef compris).');
      return;
    }
    if (1 + rows(form).length >= total + 1) {
      showLimit(form, 'Le ménage compte ' + total + ' membre(s), chef compris. Pour ajouter un autre membre, '
        + 'modifiez d\'abord le nombre de membres.');
      return;
    }
    showLimit(form, '');
    addRow(form);
  }

  document.addEventListener('click', function (e) {
    var form = e.target.closest('.js-household-edit-form');
    if (!form) return;
    if (e.target.closest('.js-add-member')) {
      tryAddMember(form);
    } else if (e.target.closest('.js-remove-member')) {
      e.target.closest('tr').remove();
      renumber(form);
      showLimit(form, '');
    } else if (e.target.closest('.js-cancel-edit')) {
      var modal = form.closest('.edit-modal');
      if (modal) {
        modal.hidden = true;
        modal.querySelector('.edit-modal-body').innerHTML = '';
      } else {
        window.location.href = form.dataset.cancelUrl || '/dashboard';
      }
    }
  });

  document.addEventListener('input', function (e) {
    if (e.target.classList.contains('js-nombre-membres')) {
      showLimit(e.target.closest('.js-household-edit-form'), '');
    }
  });
})();

// Modification depuis le tableau des ménages : le formulaire s'ouvre dans une fenêtre par-dessus
// la liste, sans quitter la page. Après enregistrement, retour sur la même liste (mêmes filtres,
// même position).
(function () {
  var modal = document.getElementById('edit-modal');
  if (!modal) return;
  var body = modal.querySelector('.edit-modal-body');

  function close() {
    modal.hidden = true;
    body.innerHTML = '';
  }

  document.addEventListener('click', function (e) {
    var btn = e.target.closest('.js-edit-household');
    if (!btn) return;
    e.preventDefault();
    var returnTo = location.pathname + location.search;
    fetch('/dashboard/households/' + btn.dataset.id + '/edit-form?returnTo=' + encodeURIComponent(returnTo))
      .then(function (res) {
        if (!res.ok) throw new Error('HTTP ' + res.status);
        // Modification refusée (ex. ménage complet pour un superviseur) : le serveur renvoie vers
        // la liste avec un message, qu'on affiche en rechargeant la page.
        if (res.redirected) {
          window.location.href = res.url;
          return null;
        }
        return res.text();
      })
      .then(function (html) {
        if (html === null) return;
        body.innerHTML = html;
        // Listes province/ville/commune du formulaire chargé (cf. initGeo plus bas).
        if (window.initGeo) window.initGeo(body);
        modal.hidden = false;
        body.scrollTop = 0;
      })
      .catch(function () {
        // Fenêtre indisponible : on se rabat sur la page de modification complète.
        window.location.href = '/dashboard/households/' + btn.dataset.id + '/edit?returnTo=' + encodeURIComponent(returnTo);
      });
  });

  modal.querySelector('.edit-modal-close').addEventListener('click', close);
  document.addEventListener('keydown', function (e) {
    var confirmOpen = document.getElementById('confirm-modal');
    if (e.key === 'Escape' && !modal.hidden && (!confirmOpen || confirmOpen.hidden)) close();
  });
})();

// Listes déroulantes enchaînées province -> ville -> commune -> quartier (formulaire de
// modification d'un ménage, fiche de repérage, sites, création des zones). Dans un conteneur .js-geo :
// - .js-geo-province / .js-geo-ville / .js-geo-commune : les listes affichées ;
// - .js-geo-*-value : champs cachés réellement envoyés (name="province", "ville", "commune"),
//   déjà remplis par le serveur avec la valeur actuelle ;
// - .js-geo-ville-other / .js-geo-commune-other : saisie libre, via l'option "Autre" (la liste de
//   référence n'est pas exhaustive) ou affichée d'office quand la liste est vide (ville sans
//   commune connue, ville saisie librement) ;
// - .js-geo-multi : à la place de .js-geo-commune, choix de plusieurs communes (zones) — liste
//   .js-geo-commune-pick (ajout dès le choix, ou par Entrée en saisie libre) ; chaque commune
//   ajoutée devient une étiquette dans .js-geo-communes-chosen (champ caché name="communes") ;
// - .js-geo-quartier / .js-geo-quartier-value / .js-geo-quartier-other (facultatifs) : quartiers
//   de la commune choisie (référentiel « Subdivision ADM-RDC »), avec saisie libre en secours ;
// - .js-geo-quartiers (zones) : quartiers des communes choisies, en cases à cocher (cf.
//   setupQuartierPicker). Sans liste de province (page « Quartiers de la zone »), la ville et les
//   communes viennent des attributs data-ville / data-communes / data-selected du bloc.
// Les données viennent de /dashboard/geo (mêmes listes que les apps de saisie), chargées une fois.
(function () {
  var AUTRE = '__autre__';
  var OTHER_LABEL = 'Autre (saisie libre)';
  var geoPromise = null;

  function loadGeo() {
    if (!geoPromise) {
      geoPromise = fetch('/dashboard/geo').then(function (res) { return res.json(); });
    }
    return geoPromise;
  }

  // Comparaison sans casse ni accents : "Kinshasa", "KINSHASA" et "KINSHASA " sont la même ville.
  function key(value) {
    return (value || '').normalize('NFD').replace(/[̀-ͯ]/g, '').trim().toUpperCase();
  }

  function option(value, label, selected) {
    var opt = document.createElement('option');
    opt.value = value;
    opt.textContent = label;
    opt.selected = !!selected;
    return opt;
  }

  // Affiche la liste ou la saisie libre. Une liste masquée ne doit pas rester "required" (le
  // navigateur bloquerait l'envoi sur un champ invisible).
  function showOther(select, other, useOther, listEmpty) {
    if (select.dataset.required === undefined) select.dataset.required = select.required ? 'true' : 'false';
    select.hidden = listEmpty;
    select.required = !listEmpty && select.dataset.required === 'true';
    other.hidden = !useOther;
    other.required = useOther && select.dataset.required === 'true';
  }

  // Remplit une liste. Liste vide : saisie libre affichée directement. Valeur actuelle absente de
  // la liste : option "Autre" choisie, avec la saisie libre pré-remplie.
  function fill(select, items, current, other) {
    select.innerHTML = '';
    select.appendChild(option('', '—', !current));
    var found = false;
    items.forEach(function (label) {
      var match = !!current && key(label) === key(current);
      found = found || match;
      select.appendChild(option(label.toUpperCase(), label, match));
    });
    if (!other) return;
    var listEmpty = items.length === 0;
    var isOther = listEmpty || (!!current && !found);
    select.appendChild(option(AUTRE, OTHER_LABEL, isOther && !listEmpty));
    showOther(select, other, isOther, listEmpty);
    other.value = isOther ? (current || '') : '';
  }

  function setup(box, geo) {
    var provinceSel = box.querySelector('.js-geo-province');
    var villeSel = box.querySelector('.js-geo-ville');
    var communeSel = box.querySelector('.js-geo-commune');
    var provinceVal = box.querySelector('.js-geo-province-value');
    var villeVal = box.querySelector('.js-geo-ville-value');
    var communeVal = box.querySelector('.js-geo-commune-value');
    var villeOther = box.querySelector('.js-geo-ville-other');
    var communeOther = box.querySelector('.js-geo-commune-other');
    var multi = box.querySelector('.js-geo-multi');
    var pickSel = multi && multi.querySelector('.js-geo-commune-pick');
    var pickOther = multi && multi.querySelector('.js-geo-commune-pick-other');
    var chosen = multi && multi.querySelector('.js-geo-communes-chosen');
    var quartierSel = box.querySelector('.js-geo-quartier');
    var quartierVal = box.querySelector('.js-geo-quartier-value');
    var quartierOther = box.querySelector('.js-geo-quartier-other');

    function villeEntry(name) {
      return geo.villes.find(function (v) { return key(v.name) === key(name); }) || null;
    }

    function villesFor(province) {
      return geo.villes
        .filter(function (v) { return !province || key(v.province) === key(province); })
        .map(function (v) { return v.name; });
    }

    function communesFor(ville) {
      var entry = villeEntry(ville);
      return entry ? entry.communes : [];
    }

    // Quartiers de la commune (clé sans casse ni accents : "KALAMU" retrouve "Kalamu").
    function quartiersFor(ville, commune) {
      var entry = villeEntry(ville);
      if (!entry || !entry.quartiers || !commune) return [];
      var found = Object.keys(entry.quartiers).find(function (c) { return key(c) === key(commune); });
      return found ? entry.quartiers[found] : [];
    }

    function renderQuartiers() {
      if (!quartierSel) return;
      fill(quartierSel, quartiersFor(villeVal.value, communeVal ? communeVal.value : ''), quartierVal.value, quartierOther);
    }

    function clearQuartier() {
      if (quartierVal) quartierVal.value = '';
    }

    function renderCommunes() {
      var communes = communesFor(villeVal.value);
      if (communeSel) {
        fill(communeSel, communes, communeVal.value, communeOther);
      }
      if (multi) {
        fill(pickSel, communes, '', pickOther);
      }
      renderQuartiers();
      if (typeof rerenderZoneQuartiers === 'function') rerenderZoneQuartiers();
    }

    function renderVilles() {
      fill(villeSel, villesFor(provinceVal.value), villeVal.value, villeOther);
      renderCommunes();
    }

    // --- Quartiers d'une zone (.js-geo-quartiers) : cases à cocher regroupées par commune
    // (quartiers du référentiel pour les communes choisies) + saisie libre d'un autre quartier.
    // Chaque quartier coché envoie un champ name="quartiers" ; au moins un est exigé.
    var qbox = box.querySelector('.js-geo-quartiers');
    function setupQuartierPicker(getVille, getCommunes, initial) {
      var list = qbox.querySelector('.js-geo-quartiers-list');
      var otherInput = qbox.querySelector('.js-geo-quartiers-other');
      var otherBtn = qbox.querySelector('.js-geo-quartiers-add');
      var counter = qbox.querySelector('.js-geo-quartiers-count');
      var extra = [];          // quartiers saisis librement
      var checked = {};        // clé -> nom, quartiers cochés
      (initial || []).forEach(function (q) { checked[key(q)] = q.toUpperCase(); });

      function updateCount() {
        if (counter) {
          var n = Object.keys(checked).length;
          counter.textContent = n ? n + ' quartier(s) choisi(s)' : 'Aucun quartier choisi';
        }
      }

      function checkbox(name) {
        var label = document.createElement('label');
        label.className = 'zones-quartier-option';
        var input = document.createElement('input');
        input.type = 'checkbox';
        input.name = 'quartiers';
        input.value = name.toUpperCase();
        input.checked = !!checked[key(name)];
        input.addEventListener('change', function () {
          if (input.checked) checked[key(name)] = name.toUpperCase();
          else delete checked[key(name)];
          updateCount();
          list.setCustomValidity && list.setCustomValidity('');
        });
        label.appendChild(input);
        label.appendChild(document.createTextNode(' ' + name));
        return label;
      }

      function render() {
        list.innerHTML = '';
        var ville = getVille();
        var known = {};
        getCommunes().forEach(function (commune) {
          var quartiers = quartiersFor(ville, commune);
          var group = document.createElement('div');
          group.className = 'zones-quartier-group';
          var title = document.createElement('div');
          title.className = 'zones-quartier-group-title';
          title.textContent = commune.toUpperCase() + (quartiers.length ? ' (' + quartiers.length + ')' : ' — aucun quartier connu, utilisez « Autre quartier »');
          group.appendChild(title);
          if (quartiers.length) {
            var all = document.createElement('button');
            all.type = 'button';
            all.className = 'zones-quartier-all';
            all.textContent = 'Tout cocher';
            all.addEventListener('click', function () {
              quartiers.forEach(function (q) { checked[key(q)] = q.toUpperCase(); });
              render();
            });
            title.appendChild(all);
          }
          var grid = document.createElement('div');
          grid.className = 'zones-quartier-grid';
          quartiers.forEach(function (q) {
            known[key(q)] = true;
            grid.appendChild(checkbox(q));
          });
          group.appendChild(grid);
          list.appendChild(group);
        });
        // Quartiers cochés hors liste (saisis librement, ou d'une commune retirée) : gardés visibles.
        var others = Object.keys(checked).filter(function (k) { return !known[k]; });
        extra.forEach(function (q) { if (!known[key(q)] && others.indexOf(key(q)) < 0) others.push(key(q)); });
        if (others.length) {
          var g = document.createElement('div');
          g.className = 'zones-quartier-group';
          var t = document.createElement('div');
          t.className = 'zones-quartier-group-title';
          t.textContent = 'Autres quartiers';
          g.appendChild(t);
          var grid2 = document.createElement('div');
          grid2.className = 'zones-quartier-grid';
          others.forEach(function (k) { grid2.appendChild(checkbox(checked[k] || k)); });
          g.appendChild(grid2);
          list.appendChild(g);
        }
        if (!list.children.length) {
          var hint = document.createElement('p');
          hint.className = 'zones-quartier-hint';
          hint.textContent = 'Choisissez d\'abord la ville et les communes : leurs quartiers s\'afficheront ici.';
          list.appendChild(hint);
        }
        updateCount();
      }

      function addOther() {
        var name = (otherInput.value || '').trim().toUpperCase();
        if (!name) return;
        checked[key(name)] = name;
        extra.push(name);
        otherInput.value = '';
        render();
      }
      if (otherBtn) otherBtn.addEventListener('click', addOther);
      otherInput.addEventListener('keydown', function (e) {
        if (e.key === 'Enter') {
          e.preventDefault();
          addOther();
        }
      });

      // Au moins un quartier avant d'envoyer (un quartier tapé mais pas encore ajouté compte).
      box.addEventListener('submit', function (e) {
        if (otherInput.value.trim()) addOther();
        if (!Object.keys(checked).length) {
          e.preventDefault();
          e.stopImmediatePropagation();
          otherInput.setCustomValidity('Choisissez au moins un quartier.');
          otherInput.reportValidity();
        }
      }, true);
      otherInput.addEventListener('input', function () { otherInput.setCustomValidity(''); });

      render();
      return render;
    }

    // Page « Quartiers de la zone » : ville et communes fixes, seul le choix des quartiers.
    if (!provinceSel) {
      if (qbox) {
        setupQuartierPicker(
          function () { return qbox.dataset.ville || ''; },
          function () { return JSON.parse(qbox.dataset.communes || '[]'); },
          JSON.parse(qbox.dataset.selected || '[]'));
      }
      return;
    }

    // --- zones : communes ajoutées une à une, affichées en étiquettes
    function addChosen(value) {
      var name = (value || '').trim().toUpperCase();
      if (!name) return;
      var exists = Array.prototype.some.call(chosen.querySelectorAll('input'), function (input) {
        return key(input.value) === key(name);
      });
      if (exists) return;
      var tag = document.createElement('span');
      tag.className = 'geo-tag';
      tag.appendChild(document.createTextNode(name));
      var hidden = document.createElement('input');
      hidden.type = 'hidden';
      hidden.name = 'communes';
      hidden.value = name;
      var remove = document.createElement('button');
      remove.type = 'button';
      remove.className = 'geo-tag-remove';
      remove.setAttribute('aria-label', 'Retirer ' + name);
      remove.textContent = '×';
      remove.addEventListener('click', function () {
        tag.remove();
        if (rerenderZoneQuartiers) rerenderZoneQuartiers();
      });
      tag.appendChild(hidden);
      tag.appendChild(remove);
      chosen.appendChild(tag);
      if (rerenderZoneQuartiers) rerenderZoneQuartiers();
    }

    function addPicked() {
      var fromList = !pickSel.hidden && pickSel.value && pickSel.value !== AUTRE;
      addChosen(fromList ? pickSel.value : pickOther.value);
      pickSel.value = '';
      pickOther.value = '';
      if (!pickSel.hidden) showOther(pickSel, pickOther, false, false);
    }

    // Création d'une zone : quartiers des communes ajoutées (étiquettes).
    var rerenderZoneQuartiers = (qbox && chosen) ? setupQuartierPicker(
      function () { return villeVal.value; },
      function () {
        return Array.prototype.map.call(chosen.querySelectorAll('input'), function (i) { return i.value; });
      },
      []) : null;

    fill(provinceSel, geo.provinces, provinceVal.value, null);
    renderVilles();

    provinceSel.addEventListener('change', function () {
      provinceVal.value = provinceSel.value;
      villeVal.value = '';
      if (communeVal) communeVal.value = '';
      clearQuartier();
      if (chosen) chosen.innerHTML = '';
      renderVilles();
    });

    villeSel.addEventListener('change', function () {
      var isOther = villeSel.value === AUTRE;
      showOther(villeSel, villeOther, isOther, false);
      villeVal.value = isOther ? villeOther.value.trim().toUpperCase() : villeSel.value;
      if (isOther) villeOther.focus();
      // Une ville de la liste impose sa province (utile si aucune province n'était choisie).
      var entry = isOther ? null : villeEntry(villeSel.value);
      if (entry && key(entry.province) !== key(provinceVal.value)) {
        provinceVal.value = entry.province;
        fill(provinceSel, geo.provinces, provinceVal.value, null);
        fill(villeSel, villesFor(provinceVal.value), villeVal.value, villeOther);
      }
      if (communeVal) communeVal.value = '';
      clearQuartier();
      if (chosen) chosen.innerHTML = '';
      renderCommunes();
    });

    villeOther.addEventListener('input', function () {
      villeVal.value = villeOther.value.trim().toUpperCase();
    });

    if (communeSel) {
      communeSel.addEventListener('change', function () {
        var isOther = communeSel.value === AUTRE;
        showOther(communeSel, communeOther, isOther, false);
        communeVal.value = isOther ? communeOther.value.trim().toUpperCase() : communeSel.value;
        if (isOther) communeOther.focus();
        clearQuartier();
        renderQuartiers();
      });
      communeOther.addEventListener('input', function () {
        communeVal.value = communeOther.value.trim().toUpperCase();
      });
    }

    if (quartierSel) {
      quartierSel.addEventListener('change', function () {
        var isOther = quartierSel.value === AUTRE;
        showOther(quartierSel, quartierOther, isOther, false);
        quartierVal.value = isOther ? quartierOther.value.trim().toUpperCase() : quartierSel.value;
        if (isOther) quartierOther.focus();
      });
      quartierOther.addEventListener('input', function () {
        quartierVal.value = quartierOther.value.trim().toUpperCase();
      });
    }

    if (multi) {
      pickSel.addEventListener('change', function () {
        var isOther = pickSel.value === AUTRE;
        showOther(pickSel, pickOther, isOther, false);
        if (isOther) pickOther.focus();
        else addPicked();
      });
      // Entrée dans la saisie libre : ajoute la commune au lieu d'envoyer le formulaire.
      pickOther.addEventListener('keydown', function (e) {
        if (e.key === 'Enter') {
          e.preventDefault();
          addPicked();
        }
      });
      // Au moins une commune avant d'envoyer (une commune tapée mais pas encore ajoutée compte).
      box.addEventListener('submit', function (e) {
        if (pickOther.value.trim()) addPicked();
        if (!chosen.querySelector('input')) {
          e.preventDefault();
          e.stopImmediatePropagation();
          (pickSel.hidden ? pickOther : pickSel).setCustomValidity('Ajoutez au moins une commune.');
          (pickSel.hidden ? pickOther : pickSel).reportValidity();
        }
      }, true);
      [pickSel, pickOther].forEach(function (el) {
        el.addEventListener('input', function () { el.setCustomValidity(''); });
        el.addEventListener('change', function () { el.setCustomValidity(''); });
      });
    }
  }

  function initGeo(root) {
    var boxes = (root || document).querySelectorAll('.js-geo:not([data-geo-ready])');
    if (!boxes.length) return;
    loadGeo().then(function (geo) {
      boxes.forEach(function (box) {
        box.dataset.geoReady = 'true';
        setup(box, geo);
      });
    });
  }

  window.initGeo = initGeo;
  initGeo(document);
})();

// Formulaire "Créer un compte" (agents.html) :
// - menu de suggestions stylé (pas un <datalist> natif, dont l'apparence ne se personnalise
//   pas) sur les champs Nom complet et Adresse mail, filtré selon les lettres tapées, à partir
//   de la liste du personnel importé (STAFF_SUGGESTIONS, injectée par agents.html, avec le rôle
//   affiché dans chaque suggestion s'il est connu) ;
// - mot de passe rempli automatiquement dès que le nom ET l'email sont renseignés à la main (sans
//   écraser une valeur déjà saisie) — fonctionne même sans personnel importé (STAFF_SUGGESTIONS
//   vide), contrairement aux suggestions elles-mêmes ; choisir une suggestion régénère toujours
//   un mot de passe neuf, même si un mot de passe était déjà rempli pour une sélection précédente
//   (un mot de passe unique par personne choisie, pas réutilisé d'une personne à l'autre).
// Choisir une suggestion remplit nom + email + rôle ; le rôle importé n'est qu'indicatif (cf.
// AgentService.createAgentFromStaffList, qui ne vérifie que nom + email, pas le rôle).
(function () {
  var form = document.getElementById('create-agent-form');
  if (!form) return;

  var nameInput = document.getElementById('create-fullname');
  var emailInput = document.getElementById('create-username');
  var passwordInput = document.getElementById('create-password');
  var roleSelect = form.querySelector('select[name="role"]');

  function escapeHtml(value) {
    var div = document.createElement('div');
    div.textContent = value == null ? '' : String(value);
    return div.innerHTML;
  }

  // Alphabet sans 0/O, 1/I/l (ambigus à l'écran) — même principe que PasswordGenerator côté
  // serveur (qui reste le filet de sécurité si ce script échoue ou est désactivé).
  var PASSWORD_CHARS = 'ABCDEFGHJKMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789';
  function generatePassword() {
    var bytes = new Uint8Array(5);
    (window.crypto || window.msCrypto).getRandomValues(bytes);
    var out = '';
    for (var i = 0; i < bytes.length; i++) out += PASSWORD_CHARS.charAt(bytes[i] % PASSWORD_CHARS.length);
    return out;
  }

  function maybeFillPassword() {
    if (!passwordInput || passwordInput.value) return; // ne remplace pas une saisie manuelle
    if (nameInput.value.trim() && emailInput.value.trim()) {
      passwordInput.value = generatePassword();
    }
  }

  // Un mot de passe neuf à chaque personne choisie dans les suggestions, même si un mot de passe
  // était déjà rempli pour la sélection précédente (maybeFillPassword, utilisé pour la saisie
  // manuelle, ne régénère pas tant que le champ n'est pas vide — ici on force, car changer de
  // personne doit changer son mot de passe).
  function forceFillPassword() {
    if (passwordInput) passwordInput.value = generatePassword();
  }

  nameInput.addEventListener('input', maybeFillPassword);
  emailInput.addEventListener('input', maybeFillPassword);

  if (typeof STAFF_SUGGESTIONS === 'undefined' || !STAFF_SUGGESTIONS.length) return;

  var combos = [
    { input: nameInput, field: 'fullName' },
    { input: emailInput, field: 'email' },
  ];

  function norm(value) {
    return (value || '').toLowerCase();
  }

  function applySelection(staff) {
    nameInput.value = staff.fullName;
    emailInput.value = staff.email;
    if (staff.role && roleSelect) {
      var known = Array.prototype.some.call(roleSelect.options, function (o) { return o.value === staff.role; });
      if (known) roleSelect.value = staff.role;
    }
    combos.forEach(function (c) { c.menu.hidden = true; });
    forceFillPassword();
  }

  combos.forEach(function (combo) {
    var menu = combo.input.closest('.combo').querySelector('.combo-menu');
    combo.menu = menu;

    function renderMenu() {
      var q = norm(combo.input.value);
      if (!q) {
        menu.hidden = true;
        return;
      }
      var matches = STAFF_SUGGESTIONS.filter(function (s) {
        return norm(s[combo.field]).indexOf(q) !== -1;
      }).slice(0, 8);
      if (!matches.length) {
        menu.hidden = true;
        return;
      }
      menu.innerHTML = matches.map(function (s) {
        var roleBadge = s.roleLabel ? '<span class="combo-option-role">' + escapeHtml(s.roleLabel) + '</span>' : '';
        return '<button type="button" class="combo-option">'
          + '<span class="combo-option-main">'
          +   '<span class="combo-option-name">' + escapeHtml(s.fullName) + '</span>'
          +   '<span class="combo-option-email">' + escapeHtml(s.email) + '</span>'
          + '</span>'
          + roleBadge
          + '</button>';
      }).join('');
      Array.prototype.forEach.call(menu.querySelectorAll('.combo-option'), function (el, i) {
        el.addEventListener('mousedown', function (e) {
          e.preventDefault(); // garde le focus pour ne pas déclencher le blur avant le clic
          applySelection(matches[i]);
        });
      });
      menu.hidden = false;
    }

    combo.input.addEventListener('input', renderMenu);
    combo.input.addEventListener('focus', renderMenu);
    combo.input.addEventListener('blur', function () {
      setTimeout(function () { menu.hidden = true; }, 150);
    });
  });
})();


// Visionneuse des photos de la fiche (page détail d'un foyer, .js-photo-viewer) : clic sur une
// vignette = photo en grand ; flèches ← → (ou boutons) pour passer à la suivante, Échap ou clic
// sur le fond pour fermer, « Ouvrir l'original » pour l'afficher seule (zoom du navigateur,
// enregistrement). ↺ / ↻ (ou touche R) pivotent la photo d'un quart de tour ; le fichier d'origine
// n'est jamais modifié. L'angle part de la rotation enregistrée (data-rotation) et s'applique aussi
// à la vignette. Pour l'administrateur et le superviseur de l'équipe (data-rotation-save), il est
// enregistré à chaque clic ; pour les autres profils, il ne vaut que pendant la visite.
(function () {
  var links = Array.prototype.slice.call(document.querySelectorAll('.js-photo-viewer'));
  if (!links.length) return;
  var index = 0;
  var angles = links.map(function (a) { return (parseInt(a.getAttribute('data-rotation'), 10) || 0) % 360; });
  var canSave = !!document.querySelector('[data-rotation-save]');
  var overlay = document.createElement('div');
  overlay.className = 'photo-viewer';
  overlay.hidden = true;
  overlay.innerHTML = '<img alt="">'
    + '<button type="button" class="pv-close" aria-label="Fermer">✕ Fermer</button>'
    + '<button type="button" class="pv-prev" aria-label="Photo précédente">‹</button>'
    + '<button type="button" class="pv-next" aria-label="Photo suivante">›</button>'
    + '<button type="button" class="pv-rot-left" aria-label="Pivoter vers la gauche" title="Pivoter vers la gauche">↺</button>'
    + '<button type="button" class="pv-rot-right" aria-label="Pivoter vers la droite" title="Pivoter vers la droite (R)">↻</button>'
    + '<a class="pv-open" target="_blank" rel="noopener">Ouvrir l\'original</a>'
    + '<span class="pv-count"></span>'
    + '<span class="pv-status" aria-live="polite"></span>';
  document.body.appendChild(overlay);
  var img = overlay.querySelector('img');
  var open = overlay.querySelector('.pv-open');
  var count = overlay.querySelector('.pv-count');
  var status = overlay.querySelector('.pv-status');
  var multiple = links.length > 1;
  overlay.querySelector('.pv-prev').hidden = !multiple;
  overlay.querySelector('.pv-next').hidden = !multiple;

  function show(i) {
    index = (i + links.length) % links.length;
    img.src = links[index].href;
    open.href = links[index].href;
    count.textContent = multiple ? (index + 1) + ' / ' + links.length : '';
    status.textContent = '';
    applyAngle();
    overlay.hidden = false;
  }
  function applyAngle() {
    var a = angles[index];
    img.style.transform = a ? 'rotate(' + a + 'deg)' : '';
    img.classList.toggle('pv-quart', a % 180 !== 0);
    var thumb = links[index].querySelector('img');
    if (thumb) {
      thumb.style.transform = a ? 'rotate(' + a + 'deg)' : '';
    }
  }
  function rotate(step) {
    angles[index] = (angles[index] + step + 360) % 360;
    applyAngle();
    if (canSave) save(index, angles[index]);
  }
  function save(i, angle) {
    var meta = document.querySelector('meta[name="_csrf"]');
    var header = document.querySelector('meta[name="_csrf_header"]');
    var headers = {};
    if (meta && header) headers[header.content] = meta.content;
    fetch(links[i].getAttribute('href') + '/rotation?angle=' + angle, { method: 'POST', credentials: 'same-origin', headers: headers })
      .then(function (r) {
        status.textContent = r.ok ? 'Rotation enregistrée' : 'Rotation non enregistrée';
      })
      .catch(function () { status.textContent = 'Rotation non enregistrée (réseau)'; });
  }
  function close() { overlay.hidden = true; img.removeAttribute('src'); }

  links.forEach(function (a, i) {
    var t = a.querySelector('img');
    if (t && angles[i]) t.style.transform = 'rotate(' + angles[i] + 'deg)';
    a.addEventListener('click', function (e) { e.preventDefault(); show(i); });
  });
  overlay.querySelector('.pv-close').addEventListener('click', close);
  overlay.querySelector('.pv-rot-left').addEventListener('click', function (e) { e.stopPropagation(); rotate(-90); });
  overlay.querySelector('.pv-rot-right').addEventListener('click', function (e) { e.stopPropagation(); rotate(90); });
  overlay.querySelector('.pv-prev').addEventListener('click', function (e) { e.stopPropagation(); show(index - 1); });
  overlay.querySelector('.pv-next').addEventListener('click', function (e) { e.stopPropagation(); show(index + 1); });
  overlay.addEventListener('click', function (e) { if (e.target === overlay) close(); });
  document.addEventListener('keydown', function (e) {
    if (overlay.hidden) return;
    if (e.key === 'Escape') close();
    else if (e.key === 'ArrowLeft' && multiple) show(index - 1);
    else if (e.key === 'ArrowRight' && multiple) show(index + 1);
    else if (e.key === 'r' || e.key === 'R') rotate(e.shiftKey ? -90 : 90);
  });
})();

// Hauteur de l'en-tête collant (.topbar), exposée en --topbar-h pour que la barre de filtres
// des statistiques se colle juste en dessous au lieu de le recouvrir.
(function () {
  var topbar = document.querySelector('.topbar');
  if (!topbar) return;
  function update() {
    document.documentElement.style.setProperty('--topbar-h', topbar.offsetHeight + 'px');
  }
  update();
  window.addEventListener('resize', update);
})();

// Pagination sans rechargement (tous les tableaux paginés : foyers, archives, comptes, repérage,
// sites d'une zone, liste des foyers des Statistiques) : un clic sur un numéro ou une flèche relit
// la page demandée et ne remplace que les lignes, le total et la pagination du tableau. On reste
// sur le tableau ; s'il commence plus haut que l'écran, on remonte juste à son début. L'adresse
// suit, pour qu'un rechargement garde la page. Sans réseau, le lien s'ouvre normalement.
(function () {
  var CARDS = '.table-card, .js-live-card';

  function cardKey(card) {
    if (card.id) return { id: card.id };
    var others = Array.prototype.filter.call(document.querySelectorAll(CARDS), function (c) { return !c.id; });
    return { index: others.indexOf(card) };
  }

  function findCard(doc, key) {
    if (key.id) return doc.getElementById(key.id);
    var others = Array.prototype.filter.call(doc.querySelectorAll(CARDS), function (c) { return !c.id; });
    return others[key.index] || null;
  }

  // Remplace le contenu (et non l'élément) : les scripts des pages gardent leurs références.
  function swapContent(card, fresh, selector) {
    var oldEl = card.querySelector(selector);
    var newEl = fresh.querySelector(selector);
    if (oldEl && newEl) {
      oldEl.innerHTML = newEl.innerHTML;
      oldEl.style.display = '';
    } else if (oldEl) {
      oldEl.innerHTML = '';
    } else if (newEl) {
      card.appendChild(newEl);
    }
  }

  // Hauteur des barres collées en haut (en-tête, filtres des Statistiques) au-dessus du tableau.
  function stickyOffset() {
    var h = 0;
    document.querySelectorAll('.topbar, .stats-filters').forEach(function (el) {
      var style = getComputedStyle(el);
      if (style.position === 'sticky' || style.position === 'fixed') h = Math.max(h, el.getBoundingClientRect().bottom);
    });
    return h + 8;
  }

  var pending = null;
  document.addEventListener('click', function (e) {
    var link = e.target.closest && e.target.closest('.table-card-footer a.page-link');
    if (!link || e.button !== 0 || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
    var item = link.closest('.page-item');
    if (item && (item.classList.contains('disabled') || item.classList.contains('active'))) { e.preventDefault(); return; }
    var card = link.closest(CARDS);
    var href = link.getAttribute('href');
    if (!card || !href || href.charAt(0) === '#') return;
    e.preventDefault();
    var url = new URL(href, location.href);
    var key = cardKey(card);
    if (pending) pending.abort();
    pending = new AbortController();
    var current = pending;
    card.classList.add('is-searching');
    fetch(url.pathname + url.search, { signal: pending.signal, credentials: 'same-origin' })
      .then(function (res) {
        if (!res.ok) throw new Error('HTTP ' + res.status);
        return res.text();
      })
      .then(function (text) {
        var doc = new DOMParser().parseFromString(text, 'text/html');
        var fresh = findCard(doc, key);
        if (!fresh || !fresh.querySelector('tbody')) { location.href = url.href; return; } // session expirée…
        swapContent(card, fresh, 'tbody');
        swapContent(card, fresh, '.table-card-count');
        swapContent(card, fresh, '.table-card-footer');
        history.replaceState(history.state, '', url.pathname + url.search + url.hash);
        var offset = stickyOffset();
        var top = card.getBoundingClientRect().top;
        if (top < offset) window.scrollBy(0, top - offset);
      })
      .catch(function (err) { if (!err || err.name !== 'AbortError') location.href = url.href; })
      .finally(function () { if (pending === current) card.classList.remove('is-searching'); });
  });
})();
