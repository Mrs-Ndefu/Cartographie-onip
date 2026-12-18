import os, re
M=os.path.dirname(os.path.abspath(__file__))+'/'
s=open(M+'manuel.html',encoding='utf-8').read()
head,body=s.split('<body>',1)
def between(a,b):
    i=body.index(a); j=body.index(b,i); return body[i:j]
p1   = between('<h1>1. Présentation</h1>','<h1>2. Tableau de bord web</h1>')
web  = between('<h1>2. Tableau de bord web</h1>','<h1>3. Application mobile</h1>')
app  = between('<h1>3. Application mobile</h1>','<h1>4. Questions fréquentes')
faq  = between('<h1>4. Questions fréquentes','<h1>5. Aide-mémoire')
aide = body[body.index('<h1>5. Aide-mémoire'):body.index('</body>')]
rows = re.findall(r'  <tr><td>.*?</tr>\n',faq)
def row(debut): r=[x for x in rows if x.startswith('  <tr><td>'+debut)]; assert len(r)==1,debut; return r[0]
blocs = {m.group(1):m.group(0) for m in re.finditer(r'<div class="avoid">\n<h2>([^<]+)</h2>.*?</ol>\n</div>\n',aide,re.S)}
assert len(blocs)==6, blocs.keys()
def faq_table(titre,debuts,extra=''):
    return (f'<h1>{titre}</h1>\n<table>\n  <tr><th style="width:36%">Problème</th><th>Que faire</th></tr>\n'
            + ''.join(row(d) for d in debuts) + extra + '</table>\n\n')
def aide_html(titre,roles): return f'<h1>{titre}</h1>\n' + ''.join(blocs[r] for r in roles) + '\n'
def toc(parts):
    out='<h1>Sommaire</h1>\n<div class="toc">\n'
    for p,subs in parts:
        out+=f'  <div class="part">{p}</div>\n'+''.join(f'  <div>{x}</div>\n' for x in subs)
    return out+'</div>\n\n'
def toc_from(html):  # titres h2 numérotés d'une section
    return [re.sub(r'\s*\((administrateur|chef d\'équipe|administrateur, Direction générale|administrateur, super-superviseur)\)','',h) if not h.endswith("(chef d'équipe)") or 'Mon équipe' not in h else h
            for h in re.findall(r'<h2>(\d+\.\d+ [^<]+)</h2>',html)]
def cover(titre,sub,box,public):
    return f'''<section class="cover">
  <div class="tag">ONIP — République Démocratique du Congo</div>
  <h1>Cartographie ONIP<br>{titre}</h1>
  <div class="sub">{sub}</div>
  <div class="box">
{box}    <div><strong>Version décrite :</strong> application 2.6 — décembre 2026</div>
  </div>
  <p style="margin-top:6mm;font-size:9.5pt"><strong>Pour qui :</strong> {public}</p>
  <p style="margin-top:6mm;color:#5b6673;font-size:8.5pt">Les captures d'écran de ce manuel ont été prises sur un environnement de test : les noms, zones et chiffres qui y figurent sont fictifs.</p>
</section>

'''
def page(titre_court, contenu):
    h=head.replace("Manuel d'utilisation · page", titre_court+' · page').replace("<title>Cartographie ONIP — Manuel d'utilisation</title>",f'<title>Cartographie ONIP — {titre_court}</title>')
    assert h!=head
    return h+'<body>\n\n'+contenu+'</body>\n</html>\n'

BOX_SERVEUR='    <div><strong>Adresse du serveur dans l\'application :</strong> <span class="k">https://172.16.0.214</span></div>\n'
BOX_APK='    <div><strong>Téléchargement de l\'application :</strong> <span class="k">http://172.16.0.214:8000</span></div>\n'
BOX_WEB='    <div><strong>Tableau de bord web :</strong> <span class="k">https://172.16.0.214/dashboard</span></div>\n'
BOX_LOGIN='    <div><strong>Connexion :</strong> e-mail ou matricule ONIP (ex. <span class="k">ONIP-00012</span>)</div>\n'

# ---------------- Manuel BACKEND (tableau de bord web) ----------------
p1_web = p1.replace('<h2>1.3 Adresses, comptes et matricules</h2>',
  '<div class="tip">L\'utilisation de l\'<strong>application mobile</strong> (agents et chefs d\'équipe sur le terrain) est décrite dans un manuel séparé : <strong>Manuel utilisateur — Application mobile</strong>.</div>\n\n<h2>1.3 Adresses, comptes et matricules</h2>')
assert p1_web!=p1
faq_web = faq_table('3. Questions fréquentes et dépannage',[
  "La personne n'a pas", 'Matricule oublié', 'Import du fichier', '« Ce nom ne correspond', '« Aucune zone', 'Les listes de communes',
  'Mot de passe oublié', 'Compte bloqué', 'Je ne peux plus modifier', 'Précision entre 3 et 5', 'Photo de profil', 'Alerte de sécurité', 'Une page web'])
faq_web = faq_web.replace('<td>Je ne peux plus modifier une fiche sur le téléphone</td><td>Elle a déjà été envoyée au serveur. Demandez la correction à l\'administrateur (tableau de bord).</td>',
  '<td>Le terrain demande de corriger une fiche déjà envoyée</td><td>Une fiche envoyée ne se modifie plus sur le téléphone. L\'administrateur la corrige depuis le tableau de bord (fiche du foyer → Modifier, voir 2.3).</td>')
faq_web = faq_web.replace('<td>Précision entre 3 et 5 m</td><td>Accepté (« Enregistrer quand même »), mais relevez à nouveau si possible : le foyer sera signalé « GPS &gt; 3 m » au tableau de bord pour contrôle.</td>',
  '<td>Foyer signalé « GPS &gt; 3 m »</td><td>L\'agent a enregistré avec une précision entre 3 et 5 m (au-delà de 5 m, l\'application refuse l\'enregistrement). Filtrez la liste avec « GPS &gt; 3 m » (voir 2.2), contrôlez la position sur la carte et, si besoin, faites refaire le relevé. Conseil à donner à l\'agent : se placer à découvert, devant l\'entrée de la parcelle, et attendre quelques secondes avant de relever la position.</td>')
assert 'Le terrain demande' in faq_web and 'Foyer signalé' in faq_web and 'quand même' not in faq_web, faq_web[-2500:]
backend = (cover("Manuel backend<br>Tableau de bord web",
                 "Administration, supervision et suivi<br>Adressage des foyers et repérage des sites",
                 BOX_WEB+BOX_LOGIN+BOX_APK,
                 "administrateurs, super-superviseurs, superviseurs, chefs d'équipe (gestion de leurs agents) et Direction générale.")
  + toc([('1. Présentation',['1.1 À quoi sert l\'outil','1.2 Les rôles et ce que chacun peut faire','1.3 Adresses, comptes et matricules']),
         ('2. Tableau de bord web',toc_from(web)),('3. Questions fréquentes et dépannage',[]),('4. Aide-mémoire par rôle',[])])
  + p1_web + web + faq_web
  + aide_html('4. Aide-mémoire par rôle',['Administrateur','Super-superviseur','Superviseur',"Chef d'équipe",'Direction générale']))
open(M+'manuel-backend.html','w',encoding='utf-8').write(page('Manuel backend (tableau de bord web)',backend))

# ---------------- Manuel UTILISATEUR (application mobile) ----------------
p1_app = '''<h1>1. Présentation</h1>

<h2>1.1 À quoi sert l'application</h2>
<p>L'application mobile <strong>Cartographie ONIP</strong> (téléphone Android) sert sur le terrain à :</p>
<ul>
  <li><strong>L'adressage des foyers</strong> : enregistrer chaque foyer (chef de foyer, membres, adresse, position GPS, photos).</li>
  <li><strong>Le repérage de sites</strong> (chefs d'équipe) : évaluer des bâtiments ou terrains candidats (bureaux d'état civil, écoles, etc.) à l'aide d'un questionnaire.</li>
</ul>
<p>Elle fonctionne <strong>même sans réseau</strong> : les fiches restent sur le téléphone, puis sont envoyées au serveur depuis le réseau du bureau. Elles sont ensuite contrôlées par les responsables sur le tableau de bord web.</p>

<h2>1.2 Qui fait quoi dans l'application</h2>
<table>
  <tr><th style="width:20%">Rôle</th><th>Dans l'application</th></tr>
  <tr><td><strong>Agent</strong></td><td>Adressage des foyers de sa zone.</td></tr>
  <tr><td><strong>Chef d'équipe</strong></td><td>Adressage, repérage de sites, <strong>Mon équipe</strong> (quartiers de ses agents, blocage).</td></tr>
</table>
'''
note = re.search(r'<div class="note"><strong>Zones, communes et quartiers\.</strong>.*?</div>\n',p1).group(0)
p1_app += note + '''
<h2>1.3 Adresses, compte et matricule</h2>
<table>
  <tr><th style="width:40%">Quoi</th><th>Adresse</th></tr>
  <tr><td>Page de téléchargement de l'application</td><td><span class="k">http://172.16.0.214:8000</span></td></tr>
  <tr><td>Adresse du serveur à saisir dans l'application</td><td><span class="k">https://172.16.0.214</span></td></tr>
</table>
<ul>
  <li><strong>Votre compte est créé par votre responsable</strong>, qui vous remet votre <strong>matricule ONIP</strong> (ex. <span class="k">ONIP-00012</span>) et un mot de passe. Changez ce mot de passe depuis votre profil.</li>
  <li><strong>On se connecte avec son e-mail ou son matricule</strong>, et son mot de passe. Sans adresse e-mail, utilisez le matricule. Il peut se taper <span class="k">ONIP-00012</span>, <span class="k">onip12</span> ou <span class="k">ONIP 12</span>.</li>
  <li>Les <strong>dates</strong> se saisissent au format <strong>JJ-MM-AAAA</strong> (ex. <span class="k">09-12-2026</span>) : il suffit de taper les chiffres, les tirets s'ajoutent tout seuls.</li>
  <li>Le serveur n'est joignable que depuis le <strong>réseau du bureau</strong> (Wi-Fi ou câble). Sur le terrain, l'application travaille hors connexion.</li>
</ul>

'''
app_u = app
for n in range(9,0,-1): app_u = app_u.replace(f'<h2>3.{n} ',f'<h2>2.{n} ')
app_u = app_u.replace('<h1>3. Application mobile</h1>','<h1>2. Utiliser l\'application</h1>')
app_u = re.sub(r'voir 3\.(\d)', r'voir 2.\1', app_u)
assert '<h2>3.' not in app_u and not re.search(r'voir [13-9]\.\d',app_u)
faq_app = faq_table('3. Questions fréquentes et dépannage',[
  "L'application ne trouve", 'Matricule oublié', 'Mot de passe oublié', 'Compte bloqué', '« Aucune zone', 'Les listes de communes',
  'Une fiche reste', 'Envoi : « Serveur', 'Envoi : « erreur 400', 'Je ne peux plus modifier', '« Précision insuffisante', 'Précision entre 3 et 5', 'Le lien avec le chef', 'Profil : «'])
faq_app = (faq_app.replace('<td>Le responsable le retrouve dans « Gérer les agents » (sous le nom de la personne, ou par la recherche).</td>',
                           '<td>Il est affiché dans le Profil de l\'application. Sinon, demandez-le à votre chef d\'équipe ou à l\'administrateur.</td>')
                  .replace('<td>L\'administrateur (ou le responsable) le réinitialise : « Gérer les agents » → Gérer → Réinitialiser.</td>',
                           '<td>Demandez à votre chef d\'équipe ou à l\'administrateur de le réinitialiser, puis changez-le dans votre profil.</td>')
                  .replace('<td>Le chef d\'équipe le débloque dans Mon équipe ; l\'administrateur peut aussi réactiver le compte depuis le web.</td>',
                           '<td>Contactez votre chef d\'équipe : il le débloque dans Mon équipe (l\'administrateur peut aussi le réactiver).</td>')
                  .replace('<td>Le responsable affecte une zone (page « Affecter »), puis la personne revient sur l\'accueil avec le réseau.</td>',
                           '<td>Demandez à votre responsable de vous affecter une zone, puis revenez sur l\'accueil avec le réseau du bureau.</td>')
                  .replace('Demandez au superviseur (web) ou au chef d\'équipe (Mon équipe) d\'en ajouter.', 'Demandez à votre chef d\'équipe ou à votre superviseur d\'en ajouter.')
                  .replace('Demandez la correction à l\'administrateur (tableau de bord).', 'Demandez la correction à votre chef d\'équipe ou à l\'administrateur, qui la fait sur le tableau de bord.'))
for a in ['Gérer les agents','page « Affecter »','(web)','Le responsable le retrouve']: assert a not in faq_app, a
aide_ce = blocs["Chef d'équipe"].replace('<li>Créer ses agents sur le web (« Gérer les agents ») et leur transmettre matricule et mot de passe.</li>',
   '<li>Ses agents sont créés sur le tableau de bord web (voir le manuel backend) : leur transmettre matricule et mot de passe.</li>')
assert aide_ce!=blocs["Chef d'équipe"]
utilisateur = (cover("Manuel utilisateur<br>Application mobile",
                     "Adressage des foyers et repérage des sites<br>sur le terrain, avec ou sans réseau",
                     BOX_APK+BOX_SERVEUR+BOX_LOGIN,
                     "agents et chefs d'équipe sur le terrain.")
  + toc([('1. Présentation',['1.1 À quoi sert l\'application','1.2 Qui fait quoi dans l\'application','1.3 Adresses, compte et matricule']),
         ('2. Utiliser l\'application',re.findall(r'<h2>(\d+\.\d+ [^<]+)</h2>',app_u)),('3. Questions fréquentes et dépannage',[]),('4. Aide-mémoire',[])])
  + p1_app + app_u + faq_app + '<h1>4. Aide-mémoire</h1>\n' + blocs['Agent'] + aide_ce + '\n')
open(M+'manuel-utilisateur.html','w',encoding='utf-8').write(page('Manuel utilisateur (application mobile)',utilisateur))
print('ok')
