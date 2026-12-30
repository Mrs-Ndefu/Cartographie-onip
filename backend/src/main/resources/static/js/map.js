// Carte des foyers (adressage) et des sites (repérage), avec contours administratifs — partagée
// par le tableau de bord et la page Statistiques. Les données viennent de la page :
//   window.CARTO_MAP = { mapPoints, sitePoints, zoomToPoints, boundariesUrl, anonymous }
// anonymous : sans nom du chef de foyer ni lien vers les fiches (Direction générale, qui n'a pas
// accès aux fiches individuelles).
(function () {
  if (!document.getElementById('dashboard-map') || typeof L === 'undefined') return;
  const DATA = window.CARTO_MAP || {};
  const ANONYMOUS = !!DATA.anonymous;

  // Carte : tous les foyers correspondant aux filtres (pas seulement la page du tableau). Dès
  // qu'une province, une ville, une commune ou une zone est choisie, la carte zoome pour cadrer
  // exactement les foyers trouvés.
  const mapPoints = DATA.mapPoints || [];
  const zoomToPoints = !!DATA.zoomToPoints;
  // Centre et zoom couvrant toute la RDC, utilisés quand aucun point n'est disponible.
  const DRC_CENTER = [-2.9, 23.6];
  const DRC_ZOOM = 5;
  const map = L.map('dashboard-map', {
    minZoom: 4,
    maxZoom: 19,
    zoomSnap: 0.5,
    scrollWheelZoom: true
  }).setView(DRC_CENTER, DRC_ZOOM);
  L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    attribution: '&copy; OpenStreetMap contributors',
    maxZoom: 19
  }).addTo(map);
  L.control.scale({ imperial: false }).addTo(map);

  function escapeMapText(value) {
    var div = document.createElement('div');
    div.textContent = value == null ? '' : String(value);
    return div.innerHTML;
  }

  // Deux couches : relevés GPS d'adressage (ménages) en orange, sites de repérage en vert. Le
  // sélecteur au-dessus de la carte affiche l'une, l'autre ou les deux, et recadre la carte
  // sur les points visibles pour que le changement se voie immédiatement.
  const sitePoints = DATA.sitePoints || [];

  // Couleurs de la carte : orange = adressage (ménages), vert = repérage (sites).
  const ADRESSAGE_COLOR = '#f08a24';
  const REPERAGE_COLOR = '#1f9d55';

  // Point de la carte : cercle plein bordé de blanc (orange = adressage, vert = repérage).
  function dotStyle(color) {
    return { radius: 7, color: '#ffffff', weight: 2, fillColor: color, fillOpacity: 0.95, bubblingMouseEvents: false };
  }

  // Zoom sur un point : un clic sur un point (carte éloignée) vole jusqu'à lui au niveau rue
  // puis ouvre sa fiche ; la fiche propose « Zoomer + », « Zoomer − » et « Centrer ici ».
  const POINT_ZOOM = 17;

  function zoomableDot(marker, html) {
    marker.bindPopup(html
      + '<div class="map-popup-zoom">'
      + '<button type="button" data-zoom="in" title="Zoomer sur ce point">Zoomer +</button>'
      + '<button type="button" data-zoom="out" title="Dézoomer">Zoomer −</button>'
      + '<button type="button" data-zoom="center" title="Centrer la carte sur ce point">Centrer ici</button>'
      + '</div>', { autoPan: true });
    marker.off('click');
    marker.on('click', function (e) {
      L.DomEvent.stopPropagation(e);
      if (map.getZoom() < POINT_ZOOM - 1) {
        map.once('moveend', function () { marker.openPopup(); });
        map.flyTo(marker.getLatLng(), POINT_ZOOM, { duration: 0.8 });
      } else {
        marker.openPopup();
      }
    });
    marker.on('popupopen', function (e) {
      e.popup.getElement().querySelectorAll('[data-zoom]').forEach(function (btn) {
        btn.onclick = function () {
          var at = marker.getLatLng();
          var action = btn.getAttribute('data-zoom');
          var zoom = action === 'in' ? Math.min(map.getZoom() + 2, map.getMaxZoom())
            : action === 'out' ? Math.max(map.getZoom() - 2, map.getMinZoom())
            : map.getZoom();
          map.flyTo(at, zoom, { duration: 0.5 });
        };
      });
    });
    return marker;
  }

  // Deux niveaux d'affichage selon le zoom :
  //  - vue globale (zoom < DETAIL_ZOOM) : une bulle par province, placée au centre de ses
  //    points, avec le nombre de relevés d'adressage (orange) et de repérages (vert) ;
  //  - vue détaillée (zoom >= DETAIL_ZOOM) : chaque point GPS individuellement.
  // Cliquer sur une bulle sélectionne la province : la carte zoome dessus et ses points
  // d'adressage et de repérage restent affichés quel que soit le zoom (les autres provinces
  // restent en bulles), jusqu'à ce qu'on choisisse une autre province ou la vue globale.
  // Molette, double-clic, pincement et boutons +/- restent libres pour zoomer comme on veut.
  const DETAIL_ZOOM = 9;
  const LABELS_ZOOM = 6.5;
  const NO_PROVINCE = 'Province non renseignée';

  // Province d'un point : celle saisie, sinon celle du point renseigné le plus proche (moins
  // d'environ 100 km), pour que les fiches sans province rejoignent la bonne bulle au lieu
  // d'en créer une seconde au même endroit.
  const knownPoints = mapPoints.concat(sitePoints).filter(function (p) {
    return p.province && p.province.trim();
  });

  function provinceOf(p) {
    if (p.province && p.province.trim()) return p.province.trim();
    if (p._province === undefined) {
      var best = null;
      var bestDist = 1;
      knownPoints.forEach(function (k) {
        var d = Math.hypot(k.latitude - p.latitude, k.longitude - p.longitude);
        if (d < bestDist) { bestDist = d; best = k; }
      });
      p._province = best ? best.province.trim() : NO_PROVINCE;
    }
    return p._province;
  }

  // Nombre abrégé pour les points : 999, 1K, 1,5K, 12K, 999K, 1M, 2,3M, 1G…
  function compactCount(n) {
    var units = ['', 'K', 'M', 'G'];
    var i = 0;
    while (n >= 1000 && i < units.length - 1) { n /= 1000; i++; }
    if (i === 0) return String(n);
    var r = n < 10 ? Math.floor(n * 10) / 10 : Math.floor(n);
    return String(r).replace('.', ',') + units[i];
  }

  // Foyers d'une même parcelle (même relevé GPS) : un seul point, avec leur nombre ; le clic
  // donne la liste des foyers. Un foyer seul sur sa parcelle garde le point simple.
  const parcelles = [];
  const parcelleById = {};
  mapPoints.forEach(function (p) {
    var group = p.parcelle ? parcelleById[p.parcelle] : null;
    if (group) { group.push(p); return; }
    group = [p];
    if (p.parcelle) parcelleById[p.parcelle] = group;
    parcelles.push(group);
  });

  function parcelleMarker(group) {
    var first = group[0];
    var rows = ANONYMOUS ? '' : '<ul class="map-popup-foyers">' + group.map(function (p) {
      return '<li><a href="/dashboard/households/' + encodeURIComponent(p.id) + '">' + escapeMapText(p.codeMenage || '(sans code)') + '</a>'
        + (p.complet ? '' : ' <span class="map-popup-incomplet">incomplet</span>')
        + '<br>' + escapeMapText(p.chef)
        + (p.emplacement ? ' <span class="map-popup-muted">' + escapeMapText(p.emplacement) + '</span>' : '') + '</li>';
    }).join('') + '</ul>';
    var m = zoomableDot(L.marker([first.latitude, first.longitude], {
      icon: L.divIcon({
        className: 'parcelle-dot-wrap',
        html: '<span class="parcelle-dot" style="background:' + ADRESSAGE_COLOR + '">' + compactCount(group.length) + '</span>',
        iconSize: [24, 24],
        iconAnchor: [12, 12]
      }),
      title: group.length + ' foyers sur cette parcelle'
    }), '<strong>Parcelle — ' + group.length + ' foyers</strong>' + rows
      + '<span class="map-popup-muted">' + escapeMapText(provinceOf(first)) + '</span>');
    m.province = provinceOf(first);
    m.kind = 'adressage';
    return m;
  }

  const adressageLayer = L.featureGroup(parcelles.map(function (group) {
    if (group.length > 1) return parcelleMarker(group);
    var p = group[0];
    // Même point orange pour tous les foyers, complets ou non (le statut est indiqué au clic).
    var m = zoomableDot(L.circleMarker([p.latitude, p.longitude], dotStyle(ADRESSAGE_COLOR)),
      '<strong>Adressage</strong>' + (p.complet ? '' : ' <span class="map-popup-incomplet">incomplet</span>') + '<br>'
        + (ANONYMOUS ? '' : escapeMapText(p.codeMenage || '(sans code)') + '<br>' + escapeMapText(p.chef) + '<br>')
        + '<span class="map-popup-muted">' + escapeMapText(provinceOf(p)) + '</span>');
    m.province = provinceOf(p);
    m.kind = 'adressage';
    return m;
  }));

  const reperageLayer = L.featureGroup(sitePoints.map(function (s) {
    var m = zoomableDot(L.circleMarker([s.latitude, s.longitude], dotStyle(REPERAGE_COLOR)),
      '<strong>Repérage</strong><br>'
        + escapeMapText(s.nomSite || '(site sans nom)')
        + (s.lieu ? '<br>' + escapeMapText(s.lieu) : '')
        + '<br><span class="map-popup-muted">' + escapeMapText(provinceOf(s)) + '</span>'
        + (ANONYMOUS ? '' : '<br><a href="/dashboard/sites/' + encodeURIComponent(s.id) + '">Voir la fiche</a>'));
    m.province = provinceOf(s);
    m.kind = 'reperage';
    return m;
  }));

  // Points réellement posés sur la carte (selon zoom, filtre et province sélectionnée).
  const pointsLayer = L.featureGroup().addTo(map);
  var selectedProvince = null;

  const provinceLayer = L.layerGroup();

  // Regroupe les points visibles (selon le filtre Adressage/Repérage) par province.
  function groupByProvince(key) {
    var groups = {};
    function add(points, kind) {
      points.forEach(function (p) {
        var name = provinceOf(p);
        var g = groups[name] || (groups[name] = { name: name, adressage: 0, reperage: 0, latlngs: [] });
        g[kind] += 1;
        g.latlngs.push([p.latitude, p.longitude]);
      });
    }
    if (key !== 'reperage') add(mapPoints, 'adressage');
    if (key !== 'adressage') add(sitePoints, 'reperage');
    return Object.keys(groups).map(function (k) { return groups[k]; });
  }

  // Point de province avec son nombre de points (orange = adressage, vert = repérage) ;
  // à partir de 1000, nombre abrégé (1,2K, 15K, 1M) et nombre exact au survol.
  function countPin(color, count) {
    var kind = color === ADRESSAGE_COLOR ? 'adressage' : 'reperage';
    return '<span class="province-dot' + (count >= 1000 ? ' province-dot--abrege' : '') + '" data-kind="' + kind + '" style="background:' + color + '"'
      + (count >= 1000 ? ' title="' + count.toLocaleString('fr-FR') + '"' : '') + '>' + compactCount(count) + '</span>';
  }

  // Une paire d'épingles par province (seulement celles qui ont des points pour le filtre
  // choisi), posée sur la médiane des points, avec le nom de la province en dessous.
  function provinceIcon(g) {
    var pins = '';
    if (g.adressage) pins += countPin(ADRESSAGE_COLOR, g.adressage);
    if (g.reperage) pins += countPin(REPERAGE_COLOR, g.reperage);
    var count = (g.adressage ? 1 : 0) + (g.reperage ? 1 : 0);
    var width = count * 30 + (count - 1) * 4;
    return L.divIcon({
      className: 'province-bubble-wrap',
      html: '<div class="province-pins">' + pins + '</div>'
        + '<div class="province-bubble-label"><span class="province-bubble-name">' + escapeMapText(g.name)
        + '</span></div>',
      iconSize: [width, 30],
      iconAnchor: [width / 2, 15]
    });
  }

  function median(values) {
    var v = values.slice().sort(function (a, b) { return a - b; });
    // Médiane basse (une vraie valeur, sans moyenne) : avec 2 points éloignés, la bulle reste
    // sur l'un d'eux au lieu de tomber à mi-chemin.
    return v[Math.floor((v.length - 1) / 2)];
  }

  function buildProvinceLayer(key) {
    provinceLayer.clearLayers();
    groupByProvince(key).forEach(function (g) {
      // Médiane plutôt que centre du cadre : quelques points mal localisés ne déplacent pas la
      // bulle loin de la province.
      var center = L.latLng(median(g.latlngs.map(function (ll) { return ll[0]; })),
                            median(g.latlngs.map(function (ll) { return ll[1]; })));
      var bubble = L.marker(center, {
        icon: provinceIcon(g),
        title: g.name + ' — ' + g.adressage + ' adressage(s), ' + g.reperage + ' repérage(s)',
        riseOnHover: true
      }).on('click', function (e) {
        var pin = e.originalEvent && e.originalEvent.target && e.originalEvent.target.closest
          ? e.originalEvent.target.closest('[data-kind]') : null;
        var kind = pin ? pin.getAttribute('data-kind') : null;
        // Point orange/vert : on ne garde que ce type de points (le filtre suit) ; le nom
        // de la province garde le filtre actuel.
        if (kind && kind !== currentLayer) showLayer(kind, false);
        selectProvince(g.name);
      });
      bubble.provinceName = g.name;
      bubble.addTo(provinceLayer);
    });
  }

  const layersByKey = { adressage: [adressageLayer], reperage: [reperageLayer], tout: [adressageLayer, reperageLayer] };
  var currentLayer = 'tout';

  function visibleBounds() {
    var bounds = L.latLngBounds([]);
    layersByKey[currentLayer].forEach(function (layer) {
      if (layer.getLayers().length > 0) bounds.extend(layer.getBounds());
    });
    return bounds;
  }

  function fitVisible() {
    var bounds = visibleBounds();
    if (bounds.isValid()) map.fitBounds(bounds, { padding: [40, 40], maxZoom: 16 });
  }

  // Sélectionne une province : zoom sur ses points, qui restent ensuite affichés même en
  // dézoomant.
  function selectProvince(name) {
    selectedProvince = name;
    renderForZoom();
    fitProvince(name);
  }

  // Points de la province pour le filtre courant (Tout / Adressage / Repérage).
  function provinceMarkers(name) {
    var markers = [];
    layersByKey[currentLayer].forEach(function (layer) {
      layer.eachLayer(function (m) { if (m.province === name) markers.push(m); });
    });
    return markers;
  }

  // Zoome sur les points de la province ; false s'il n'y en a aucun pour ce filtre.
  function fitProvince(name) {
    var markers = provinceMarkers(name);
    if (!markers.length) return false;
    var bounds = L.latLngBounds(markers.map(function (m) { return m.getLatLng(); }));
    map.fitBounds(bounds, { padding: [50, 50], maxZoom: 13 });
    return true;
  }

  // Affiche les bulles par province ou les points individuels selon le zoom courant.
  function renderForZoom() {
    var detailed = map.getZoom() >= DETAIL_ZOOM;
    // Vue très éloignée (pays entier) : les étiquettes se chevaucheraient, on ne garde que le
    // total dans la bulle et on montre le nom + le détail au survol.
    map.getContainer().classList.toggle('map-compact-labels', map.getZoom() < LABELS_ZOOM);
    // Points : tous en vue détaillée, sinon seulement ceux de la province sélectionnée.
    var wanted = new Set();
    layersByKey[currentLayer].forEach(function (layer) {
      layer.eachLayer(function (m) {
        if (detailed || m.province === selectedProvince) wanted.add(m);
      });
    });
    pointsLayer.eachLayer(function (m) {
      if (!wanted.has(m)) pointsLayer.removeLayer(m);
    });
    wanted.forEach(function (m) {
      if (!pointsLayer.hasLayer(m)) pointsLayer.addLayer(m);
    });
    // Bulles : en vue éloignée, pour toutes les provinces sauf celle dont on voit les points.
    if (detailed) map.removeLayer(provinceLayer); else provinceLayer.addTo(map);
    provinceLayer.eachLayer(function (b) {
      var el = b.getElement();
      if (el) el.style.display = b.provinceName === selectedProvince ? 'none' : '';
    });
    var hint = document.getElementById('map-zoom-hint');
    if (hint) {
      if (selectedProvince && !provinceMarkers(selectedProvince).length) {
        hint.textContent = 'Province ' + selectedProvince + ' : aucun point '
          + (currentLayer === 'adressage' ? "d'adressage" : currentLayer === 'reperage' ? 'de repérage' : '')
          + ' — choisissez un autre filtre ou « Vue globale »';
      } else if (selectedProvince && !detailed) {
        hint.textContent = 'Province ' + selectedProvince + ' : ses points restent affichés — cliquez sur une autre province ou « Vue globale »';
      } else {
        hint.textContent = detailed
          ? 'Vue détaillée — dézoomez pour revoir les totaux par province'
          : 'Vue par province — cliquez sur une province ou zoomez pour voir chaque point';
      }
    }
  }

  function showLayer(key, refit) {
    if (!layersByKey[key]) key = 'tout';
    currentLayer = key;
    buildProvinceLayer(key);
    document.querySelectorAll('.map-layer-btn').forEach(function (btn) {
      var active = btn.getAttribute('data-layer') === key;
      btn.classList.toggle('is-active', active);
      btn.setAttribute('aria-checked', active ? 'true' : 'false');
    });
    try { localStorage.setItem('dashboardMapLayer', key); } catch (e) { /* stockage indisponible */ }
    if (refit) {
      if (selectedProvince) fitProvince(selectedProvince); else fitVisible();
    }
    renderForZoom();
  }

  // Vue globale : cadre l'ensemble des points visibles (toutes provinces) en restant au niveau
  // des bulles par province, ou toute la RDC s'il n'y a aucun point.
  function showGlobalView() {
    selectedProvince = null;
    renderForZoom();
    var bounds = visibleBounds();
    if (bounds.isValid()) {
      map.fitBounds(bounds, { padding: [60, 60], maxZoom: DETAIL_ZOOM - 1 });
    } else {
      map.setView(DRC_CENTER, DRC_ZOOM);
    }
  }

  map.on('zoomend', renderForZoom);

  var initialLayer = 'tout';
  try { initialLayer = localStorage.getItem('dashboardMapLayer') || 'tout'; } catch (e) { /* idem */ }
  showLayer(initialLayer, zoomToPoints);
  // Sans filtre de lieu, la carte s'ouvre sur la vue globale par province.
  if (!zoomToPoints) showGlobalView();

  document.querySelectorAll('.map-layer-btn').forEach(function (btn) {
    btn.addEventListener('click', function () {
      showLayer(btn.getAttribute('data-layer'), true);
    });
  });

  var globalBtn = document.getElementById('map-global-view');
  if (globalBtn) globalBtn.addEventListener('click', showGlobalView);

  // Contours (polygones) : chargés à la demande depuis /dashboard/boundaries/{niveau}, avec les
  // chiffres de chaque contour (foyers, personnes, sites) calculés par le serveur d'après le
  // point GPS des foyers et des sites. Couleur = nombre de foyers (bleu clair -> foncé, sans
  // remplissage quand il n'y en a aucun). Les points restent au-dessus et cliquables.
  (function () {
    var select = document.getElementById('map-boundary-level');
    if (!select) return;
    var BASE_URL = DATA.boundariesUrl || '/dashboard/boundaries/';
    var STEPS = ['#cde2fb', '#86b6ef', '#3987e5', '#1c5cab', '#0d366b'];
    var legendEl = document.getElementById('map-boundary-legend');
    var exportEl = document.getElementById('map-boundary-export');
    var statusEl = document.getElementById('map-boundary-status');
    var sourceEl = document.getElementById('map-boundary-source');
    var STORAGE_KEY = 'dashboard-map-boundaries';
    map.createPane('boundaries');
    map.getPane('boundaries').style.zIndex = 350;
    var current = null;
    var requestId = 0;

    // Seuils par quantiles sur les contours qui ont au moins un foyer (5 classes au plus).
    function breaksOf(values) {
      var v = values.filter(function (x) { return x > 0; }).sort(function (a, b) { return a - b; });
      var breaks = [];
      for (var i = 1; i <= STEPS.length; i++) {
        if (!v.length) break;
        var b = v[Math.min(v.length - 1, Math.ceil(i * v.length / STEPS.length) - 1)];
        if (!breaks.length || b > breaks[breaks.length - 1]) breaks.push(b);
      }
      return breaks;
    }
    function colorOf(n, breaks) {
      if (!n) return null;
      for (var i = 0; i < breaks.length; i++) {
        if (n <= breaks[i]) return STEPS[Math.round(i * (STEPS.length - 1) / Math.max(1, breaks.length - 1))];
      }
      return STEPS[STEPS.length - 1];
    }
    function styleOf(n, breaks) {
      var fill = colorOf(n, breaks);
      return {
        pane: 'boundaries', color: '#41506a', weight: 1, opacity: 0.7,
        fillColor: fill || '#ffffff', fillOpacity: fill ? 0.55 : 0.05
      };
    }
    function renderLegend(breaks) {
      var html = '<span class="map-boundary-legend-title">Foyers</span>'
        + '<span class="map-boundary-swatch map-boundary-swatch-empty"></span><span>0</span>';
      var low = 1;
      breaks.forEach(function (b, i) {
        var color = STEPS[Math.round(i * (STEPS.length - 1) / Math.max(1, breaks.length - 1))];
        html += '<span class="map-boundary-swatch" style="background:' + color + '"></span>'
          + '<span>' + (low === b ? b : low + '–' + b) + '</span>';
        low = b + 1;
      });
      legendEl.innerHTML = html;
      legendEl.hidden = false;
    }
    function row(label, value) {
      return '<tr><th>' + label + '</th><td>' + value + '</td></tr>';
    }
    function popupOf(p, layer) {
      var where = [p.commune && p.commune !== p.name ? p.commune : null,
        p.ville && p.ville !== p.name ? p.ville : null,
        p.province && p.province !== p.name ? p.province : null].filter(Boolean).join(', ');
      var div = document.createElement('div');
      div.innerHTML = '<strong>' + escapeMapText(p.name) + '</strong>'
        + (where ? '<br><span class="map-popup-muted">' + escapeMapText(where) + '</span>' : '')
        + '<table class="map-boundary-stats">'
        + row('Foyers', p.foyers + (p.foyers ? ' (' + p.foyersComplets + ' complets)' : ''))
        + row('Personnes recensées', p.personnes)
        + row('Hommes / Femmes', p.hommes + ' / ' + p.femmes)
        + row('Sites de repérage', p.sites)
        + '</table>'
        + '<button type="button" class="map-popup-zoom-btn">Zoomer sur ce contour</button>';
      div.querySelector('button').addEventListener('click', function () {
        map.closePopup();
        map.fitBounds(layer.getBounds(), { padding: [30, 30] });
      });
      return div;
    }
    function clear() {
      if (current) map.removeLayer(current);
      current = null;
      legendEl.hidden = true;
      exportEl.hidden = true;
      sourceEl.hidden = true;
      statusEl.textContent = '';
    }
    function load(level, refit) {
      var id = ++requestId;
      clear();
      try { localStorage.setItem(STORAGE_KEY, level); } catch (e) { /* stockage indisponible */ }
      if (!level) return;
      statusEl.textContent = 'Chargement des contours…';
      fetch(BASE_URL + level, { credentials: 'same-origin', headers: { 'Accept': 'application/json' } })
        .then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); })
        .then(function (data) {
          if (id !== requestId) return;
          var features = data.features || [];
          var breaks = breaksOf(features.map(function (f) { return f.properties.foyers; }));
          current = L.geoJSON(data, {
            pane: 'boundaries',
            style: function (f) { return styleOf(f.properties.foyers, breaks); },
            onEachFeature: function (f, layer) {
              var p = f.properties;
              layer.bindTooltip(escapeMapText(p.name) + ' — ' + p.foyers + ' foyer(s)', { sticky: true, direction: 'top' });
              layer.bindPopup(function () { return popupOf(p, layer); });
              layer.on('mouseover', function () { layer.setStyle({ weight: 2.5, opacity: 1 }); });
              layer.on('mouseout', function () { current && current.resetStyle(layer); });
            }
          }).addTo(map);
          renderLegend(breaks);
          exportEl.href = BASE_URL + level + '/export.csv';
          exportEl.hidden = false;
          var withHouseholds = features.filter(function (f) { return f.properties.foyers > 0; }).length;
          statusEl.textContent = features.length + ' contour(s), dont ' + withHouseholds + ' avec des foyers';
          sourceEl.textContent = 'Source des contours : ' + (data.source || '—');
          sourceEl.hidden = false;
          var bounds = current.getBounds();
          var outside = !map.getBounds().contains(bounds) && !bounds.contains(map.getBounds());
          var small = map.getBoundsZoom(bounds) > map.getZoom() + 2;
          if (features.length && (refit === true || (refit === 'if-outside' && (outside || small)))) {
            map.fitBounds(bounds, { padding: [30, 30] });
          }
        })
        .catch(function () {
          if (id !== requestId) return;
          statusEl.textContent = 'Contours indisponibles pour le moment.';
        });
    }
    select.addEventListener('change', function () { load(select.value, true); });
    var saved = '';
    try { saved = localStorage.getItem(STORAGE_KEY) || ''; } catch (e) { saved = ''; }
    if (saved && select.querySelector('option[value="' + saved + '"]')) {
      select.value = saved;
      // Recadre seulement si les contours sont hors de la vue actuelle (ex. communes de
      // Kinshasa alors que la carte montre tout le pays) : sinon on garde le cadrage des filtres.
      load(saved, 'if-outside');
    }
  })();
})();
