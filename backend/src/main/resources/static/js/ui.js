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

// Boîte de confirmation de l'application, à la place de la fenêtre confirm() du navigateur.
// <form data-confirm="Question ?" data-confirm-texte="Précision" data-confirm-ok="Affecter" data-confirm-danger>
// Dans les textes, {nom} est remplacé par la valeur choisie dans le champ « nom » du formulaire
// (libellé de l'option pour une liste). L'événement submit n'arrive qu'après la validation du
// formulaire (champs requis) : la boîte ne s'ouvre que si l'envoi est possible.
(function () {
  var dlg, formEnCours, boutonEnCours;

  function remplir(texte, form) {
    return (texte || '').replace(/\{(\w+)\}/g, function (m, nom) {
      var champ = form.elements[nom];
      if (!champ) return m;
      if (champ.tagName === 'SELECT') return champ.selectedIndex >= 0 ? champ.options[champ.selectedIndex].text.trim() : '';
      return champ.value;
    });
  }

  function boite() {
    if (dlg) return dlg;
    dlg = document.createElement('dialog');
    dlg.className = 'ui-confirm';
    dlg.setAttribute('aria-labelledby', 'ui-confirm-titre');
    dlg.innerHTML =
      '<div class="ui-confirm-ico" aria-hidden="true">?</div>' +
      '<h2 class="ui-confirm-titre" id="ui-confirm-titre"></h2>' +
      '<p class="ui-confirm-texte"></p>' +
      '<div class="ui-confirm-actions">' +
      '<button type="button" class="btn btn-light" data-non>Annuler</button>' +
      '<button type="button" class="btn btn-primary" data-oui>Confirmer</button></div>';
    document.body.appendChild(dlg);
    dlg.querySelector('[data-non]').addEventListener('click', function () { dlg.close(); });
    dlg.querySelector('[data-oui]').addEventListener('click', function () {
      var f = formEnCours, b = boutonEnCours;
      dlg.close();
      if (!f) return;
      f.dataset.confirme = '1';
      if (f.requestSubmit) { if (b) f.requestSubmit(b); else f.requestSubmit(); } else f.submit();
    });
    // Clic à côté de la boîte = annuler.
    dlg.addEventListener('click', function (e) { if (e.target === dlg) dlg.close(); });
    dlg.addEventListener('close', function () { formEnCours = null; boutonEnCours = null; });
    return dlg;
  }

  document.addEventListener('submit', function (e) {
    var f = e.target;
    if (!f.matches || !f.matches('form[data-confirm]')) return;
    if (f.dataset.confirme === '1') { delete f.dataset.confirme; return; }
    var d = boite();
    if (!d.showModal) return; // très vieux navigateur : envoi direct
    e.preventDefault();
    e.stopImmediatePropagation();
    formEnCours = f;
    boutonEnCours = e.submitter || null;
    var danger = f.hasAttribute('data-confirm-danger');
    d.classList.toggle('is-danger', danger);
    d.querySelector('.ui-confirm-ico').textContent = danger ? '!' : '?';
    d.querySelector('.ui-confirm-titre').textContent = remplir(f.dataset.confirm, f);
    var p = d.querySelector('.ui-confirm-texte');
    p.textContent = remplir(f.dataset.confirmTexte, f);
    p.hidden = !f.dataset.confirmTexte;
    var oui = d.querySelector('[data-oui]');
    oui.textContent = f.dataset.confirmOk || 'Confirmer';
    oui.className = 'btn ' + (danger ? 'btn-danger' : 'btn-primary');
    d.showModal();
    oui.focus();
  }, true);
})();

// Messages en toasts (<section class="agents-messages toasts">) : fixés en haut à droite, visibles
// même quand la page revient sur une ancre plus bas ; bouton pour les fermer.
(function () {
  function init() {
    document.querySelectorAll('.agents-messages.toasts .alert').forEach(function (a) {
      a.setAttribute('role', a.classList.contains('alert-danger') ? 'alert' : 'status');
      var x = document.createElement('button');
      x.type = 'button';
      x.className = 'toast-fermer';
      x.setAttribute('aria-label', 'Fermer le message');
      x.textContent = '×';
      x.addEventListener('click', function () {
        a.classList.add('is-leaving');
        setTimeout(function () { a.remove(); }, 400);
      });
      a.appendChild(x);
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();

// Grille de rémunération : journalier, transport + prime par jour à la place du montant ;
// mensuel, transport + prime par mois ; autres modes, le montant seul.
(function () {
  function regler(form) {
    var mode = form.querySelector('select[name="mode"]');
    if (!mode) return;
    var jour = mode.value === 'JOURNALIER';
    var mois = mode.value === 'FORFAIT';
    var unite = jour ? ' / jour' : ' / mois';
    form.querySelectorAll('.grille-jour').forEach(function (i) {
      i.hidden = !(jour || mois);
      i.placeholder = (i.name === 'prime' ? 'Prime' : i.name === 'extra' ? 'Extra' : 'Transport') + unite;
    });
    form.querySelectorAll('.grille-autre').forEach(function (i) {
      i.hidden = jour || mois;
      i.required = !(jour || mois);
    });
  }
  function init() {
    document.querySelectorAll('form.grille-form').forEach(function (f) {
      regler(f);
      var m = f.querySelector('select[name="mode"]');
      if (m) m.addEventListener('change', function () { regler(f); });
    });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
})();

// Liste de profils avec « Autre (à saisir)… » : <span class="choix-libre"><select class="choix-liste">
// …<option value="__autre">…</option></select><input class="choix-saisie" name="…"></span>.
// Le champ texte porte la valeur envoyée ; il n'apparaît que pour « Autre ».
window.choixLibre = (function () {
  function norm(s) { return (s || '').trim().replace(/\s+/g, ' ').toLowerCase(); }
  function annoncer(inp) {
    inp.dispatchEvent(new Event('input', { bubbles: true }));
    inp.dispatchEvent(new Event('change', { bubbles: true }));
  }
  // Sélectionne l'option qui correspond au texte, sinon « Autre » (texte non vide).
  function depuisSaisie(bloc) {
    var sel = bloc.querySelector('.choix-liste'), inp = bloc.querySelector('.choix-saisie');
    var o = Array.prototype.find.call(sel.options, function (x) { return x.value !== '__autre' && x.value && norm(x.value) === norm(inp.value); });
    sel.value = o ? o.value : (inp.value.trim() ? '__autre' : '');
    afficher(bloc, false);
  }
  function afficher(bloc, focus) {
    var sel = bloc.querySelector('.choix-liste'), inp = bloc.querySelector('.choix-saisie');
    var autre = sel.value === '__autre';
    inp.hidden = !autre;
    inp.required = autre;
    if (autre && focus) inp.focus();
  }
  function brancher(bloc) {
    if (bloc.dataset.branche) return;
    bloc.dataset.branche = '1';
    var sel = bloc.querySelector('.choix-liste'), inp = bloc.querySelector('.choix-saisie');
    sel.addEventListener('change', function () {
      if (sel.value === '__autre') inp.value = '';
      else inp.value = sel.value;
      afficher(bloc, true);
      annoncer(inp);
    });
    depuisSaisie(bloc);
  }
  /** Remplace les options (ex. catégories de la grille d'une campagne), en gardant « Autre ». */
  function options(bloc, valeurs) {
    var sel = bloc.querySelector('.choix-liste');
    var autre = sel.querySelector('option[value="__autre"]');
    var vide = sel.querySelector('option[value=""]');
    sel.innerHTML = '';
    if (vide) sel.appendChild(vide);
    valeurs.forEach(function (v) { var o = document.createElement('option'); o.value = v; o.textContent = v; sel.appendChild(o); });
    if (autre) sel.appendChild(autre);
    depuisSaisie(bloc);
  }
  function init() { document.querySelectorAll('.choix-libre').forEach(brancher); }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init);
  else init();
  return { options: options, brancher: brancher };
})();

// Cloche de notification (fragments/notif-bell.html, #pending-notif-bell) : le badge affiche le
// nombre de notifications non lues et de ménages ou fiches incomplets en attente (data-pending-count, calculé côté serveur à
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

// Ajout à l'équipe d'une campagne : filtre par disponibilité (règle des dates) et par texte.
(function () {
  document.querySelectorAll('form.camp-ajout').forEach(function (form) {
    form.addEventListener('filtrer', function () {
      var etat = form.querySelector('.camp-dispo').value;
      var q = form.querySelector('.camp-filter').value.toLowerCase();
      var vus = 0;
      form.querySelectorAll('.camp-check[data-etat]').forEach(function (l) {
        var e = l.getAttribute('data-etat');
        var ok = (etat === 'TOUS' || e === etat || (etat === 'DISPO' && e !== 'PRIS'))
          && l.textContent.toLowerCase().indexOf(q) >= 0;
        l.classList.toggle('is-cache', !ok);
        if (ok) vus++;
      });
      form.querySelectorAll('.camp-bloc').forEach(function (b) {
        b.hidden = !b.querySelector('.camp-check[data-etat]:not(.is-cache)');
      });
      form.querySelector('.camp-vide').hidden = vus > 0;
    });
    // « Toute l'équipe » : coche ou décoche les personnes visibles et disponibles du bloc.
    form.querySelectorAll('.camp-bloc').forEach(function (b) {
      var maitre = b.querySelector('.js-bloc-tout');
      var nb = b.querySelector('.camp-bloc-nb');
      function cases() {
        return Array.prototype.filter.call(b.querySelectorAll('input[name="agents"]'), function (x) {
          return !x.disabled && x.offsetParent !== null;
        });
      }
      function maj() {
        var v = cases();
        var n = v.filter(function (x) { return x.checked; }).length;
        maitre.disabled = v.length === 0;
        maitre.checked = v.length > 0 && n === v.length;
        maitre.indeterminate = n > 0 && n < v.length;
        nb.textContent = v.length === 0 ? 'personne de disponible'
          : (n > 0 ? n + ' / ' + v.length + ' cochée(s)' : 'Toute l’équipe (' + v.length + ')');
      }
      maitre.addEventListener('change', function () {
        var c = maitre.checked;
        cases().forEach(function (x) {
          if (x.checked !== c) { x.checked = c; x.dispatchEvent(new Event('change', { bubbles: true })); }
        });
        maj();
      });
      b.addEventListener('change', function (e) { if (e.target !== maitre) maj(); });
      form.addEventListener('filtrer', function () { setTimeout(maj, 0); });
      form.addEventListener('change', function () { setTimeout(maj, 0); });
      maj();
    });
    form.dispatchEvent(new Event('filtrer'));
  });
})();

// « Tout cocher » au-dessus de chaque liste d'au moins 3 cases à cocher d'un même formulaire
// (équipe et zones d'une campagne, zones d'un superviseur, quartiers d'un agent…). Ne coche que
// les cases visibles et actives : respecte les filtres (disponibilité, recherche). Laisse de côté
// les cases qui enregistrent à chaque clic (js-autosubmit) et les questionnaires (qa.*).
(function () {
  function visible(b) { return !b.disabled && b.offsetParent !== null; }
  function ancetre(a, b) {
    var n = a;
    while (n && !n.contains(b)) n = n.parentElement;
    return n;
  }
  document.querySelectorAll('form').forEach(function (form) {
    var groupes = {};
    form.querySelectorAll('input[type="checkbox"][name]').forEach(function (b) {
      if (b.classList.contains('js-autosubmit') || b.name.indexOf('qa.') === 0) return;
      (groupes[b.name] = groupes[b.name] || []).push(b);
    });
    Object.keys(groupes).forEach(function (nom) {
      var cases = groupes[nom];
      if (cases.length < 3) return;
      var zone = ancetre(cases[0].closest('label') || cases[0], cases[cases.length - 1]);
      if (!zone || zone === form) zone = (cases[0].closest('label') || cases[0]).parentElement;
      var label = document.createElement('label');
      label.className = 'tout-cocher';
      var maitre = document.createElement('input');
      maitre.type = 'checkbox';
      var texte = document.createElement('span');
      label.appendChild(maitre);
      label.appendChild(texte);
      function majEtat() {
        var vues = cases.filter(visible);
        var cochees = vues.filter(function (b) { return b.checked; }).length;
        maitre.checked = vues.length > 0 && cochees === vues.length;
        maitre.indeterminate = cochees > 0 && cochees < vues.length;
        texte.textContent = maitre.checked ? 'Tout décocher' : 'Tout cocher (' + vues.length + ')';
      }
      maitre.addEventListener('change', function () {
        var cocher = maitre.checked;
        cases.filter(visible).forEach(function (b) {
          if (b.checked !== cocher) {
            b.checked = cocher;
            b.dispatchEvent(new Event('change', { bubbles: true }));
          }
        });
        majEtat();
      });
      cases.forEach(function (b) { b.addEventListener('change', majEtat); });
      form.addEventListener('filtrer', function () { setTimeout(majEtat, 0); });
      form.addEventListener('input', function () { setTimeout(majEtat, 0); });
      zone.parentElement.insertBefore(label, zone);
      majEtat();
    });
  });
})();
