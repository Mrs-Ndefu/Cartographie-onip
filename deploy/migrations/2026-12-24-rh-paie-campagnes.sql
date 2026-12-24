-- =====================================================================
-- Migration 2026-12-24 : module RH / paie / campagnes (SIRH)
-- Base : carto_onip_rdc (PostgreSQL)
--
-- Ce script amène une base de la version « adressage 2.11 » (commit 38cab6a)
-- au schéma de la nouvelle version. Il est IDEMPOTENT : on peut le relancer
-- sans risque, chaque étape vérifie si elle est déjà faite.
--
-- Note : l'application applique aussi ces changements toute seule au
-- démarrage (ddl-auto: update + AgentPhotoColumnFix). Ce script permet au
-- DSI de faire la mise à jour de la base à l'avance, ou de la vérifier.
--
-- Avant toute chose : faire une sauvegarde (deploy/backup.sh).
--
-- Exécution :
--   docker compose -f docker-compose.prod.yml exec -T postgres \
--     psql -U facm01 -d carto_onip_rdc -v ON_ERROR_STOP=1 \
--     < migrations/2026-12-24-rh-paie-campagnes.sql
-- =====================================================================

BEGIN;

-- 1. agents.photo : oid (large object) -> bytea
--    L'ancienne version stockait la photo de profil en « large object » ;
--    la nouvelle attend un bytea. Sans cette conversion, toute modification
--    d'un compte ayant une photo (désactivation, etc.) échoue (erreur 500).
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = 'public' AND table_name = 'agents'
               AND column_name = 'photo' AND data_type = 'oid') THEN
    CREATE TEMP TABLE agents_photo_lo ON COMMIT DROP AS
      SELECT photo AS lo FROM agents WHERE photo IS NOT NULL;
    ALTER TABLE agents ALTER COLUMN photo TYPE bytea
      USING CASE WHEN photo IS NULL THEN NULL ELSE lo_get(photo) END;
    PERFORM lo_unlink(lo) FROM agents_photo_lo;
  END IF;
END $$;

-- 2. Nouvelles colonnes sur les tables existantes
ALTER TABLE agents ADD COLUMN IF NOT EXISTS created_by_id uuid;
ALTER TABLE agents ADD COLUMN IF NOT EXISTS created_by_label character varying(200);
ALTER TABLE household_photos ADD COLUMN IF NOT EXISTS rotation integer DEFAULT 0 NOT NULL;

-- 3. Nouvelles tables (présences 2.11, campagnes, dossiers du personnel, contrats, congés, paie)
CREATE TABLE IF NOT EXISTS public.attendances (
    id uuid NOT NULL,
    jour date NOT NULL,
    latitude double precision,
    longitude double precision,
    marked_at timestamp(6) with time zone NOT NULL,
    marked_by character varying(255) NOT NULL,
    marked_by_name character varying(255),
    note character varying(255),
    pointe boolean DEFAULT false NOT NULL,
    precision_m double precision,
    status character varying(16) NOT NULL,
    agent_id uuid NOT NULL
);

CREATE TABLE IF NOT EXISTS public.baremes_campagne (
    id uuid NOT NULL,
    devise character varying(3) NOT NULL,
    fonction character varying(120) NOT NULL,
    maj_le timestamp(6) with time zone NOT NULL,
    maj_par character varying(200),
    mode_remuneration character varying(12) NOT NULL,
    montant numeric(14,2) NOT NULL,
    campagne_id uuid NOT NULL,
    CONSTRAINT baremes_campagne_mode_remuneration_check CHECK (((mode_remuneration)::text = ANY ((ARRAY['JOURNALIER'::character varying, 'RENDEMENT'::character varying, 'FORFAIT'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.campagne_membres (
    id uuid NOT NULL,
    ajoute_le timestamp(6) with time zone NOT NULL,
    ajoute_par character varying(255),
    agent_id uuid NOT NULL,
    campagne_id uuid NOT NULL
);

CREATE TABLE IF NOT EXISTS public.campagne_zones (
    campagne_id uuid NOT NULL,
    zone_id uuid NOT NULL
);

CREATE TABLE IF NOT EXISTS public.campagnes (
    id uuid NOT NULL,
    budget numeric(18,2),
    cloturee_at timestamp(6) with time zone,
    cloturee_par character varying(255),
    created_at timestamp(6) with time zone NOT NULL,
    created_by character varying(255),
    date_debut date NOT NULL,
    date_fin date,
    description character varying(2000),
    nom character varying(120) NOT NULL,
    objectif_jour integer NOT NULL,
    statut character varying(20) NOT NULL,
    CONSTRAINT campagnes_statut_check CHECK (((statut)::text = ANY ((ARRAY['PREPARATION'::character varying, 'EN_COURS'::character varying, 'CLOTUREE'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.conges (
    id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by character varying(160),
    date_debut date NOT NULL,
    date_fin date NOT NULL,
    decide_at timestamp(6) with time zone,
    decide_par character varying(160),
    motif character varying(500),
    motif_decision character varying(300),
    paye boolean NOT NULL,
    statut character varying(12) NOT NULL,
    type character varying(20) NOT NULL,
    dossier_id uuid NOT NULL,
    CONSTRAINT conges_statut_check CHECK (((statut)::text = ANY ((ARRAY['DEMANDE'::character varying, 'APPROUVE'::character varying, 'REFUSE'::character varying, 'ANNULE'::character varying])::text[]))),
    CONSTRAINT conges_type_check CHECK (((type)::text = ANY ((ARRAY['CONGE_ANNUEL'::character varying, 'MALADIE'::character varying, 'MATERNITE'::character varying, 'CIRCONSTANCE'::character varying, 'PERMISSION'::character varying, 'SANS_SOLDE'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.contrats (
    id uuid NOT NULL,
    conditions character varying(2000),
    created_at timestamp(6) with time zone NOT NULL,
    created_by character varying(160),
    date_debut date NOT NULL,
    date_fin date NOT NULL,
    derogation character varying(500),
    devise character varying(3),
    fonction character varying(120) NOT NULL,
    lieu_affectation character varying(200),
    mode_remuneration character varying(12),
    montant numeric(14,2),
    motif_resiliation character varying(300),
    numero character varying(20) NOT NULL,
    renouvelle_id uuid,
    resilie_le date,
    type character varying(20) NOT NULL,
    updated_at timestamp(6) with time zone,
    updated_by character varying(160),
    campagne_id uuid,
    dossier_id uuid NOT NULL,
    CONSTRAINT contrats_mode_remuneration_check CHECK (((mode_remuneration)::text = ANY ((ARRAY['JOURNALIER'::character varying, 'RENDEMENT'::character varying, 'FORFAIT'::character varying])::text[]))),
    CONSTRAINT contrats_type_check CHECK (((type)::text = ANY ((ARRAY['CONTRAT_CAMPAGNE'::character varying, 'PRESTATION'::character varying, 'ORDRE_MISSION'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.dossier_journal (
    id uuid NOT NULL,
    action character varying(500) NOT NULL,
    at timestamp(6) with time zone NOT NULL,
    dossier_id uuid NOT NULL,
    par character varying(160)
);

CREATE TABLE IF NOT EXISTS public.dossier_paie (
    dossier_id uuid NOT NULL,
    devise_salaire character varying(3),
    mode_paiement character varying(20),
    numero_paiement character varying(40),
    operateur character varying(60),
    salaire_base numeric(14,2),
    updated_at timestamp(6) with time zone,
    updated_by character varying(160)
);

CREATE TABLE IF NOT EXISTS public.dossier_pieces (
    id uuid NOT NULL,
    categorie character varying(20) NOT NULL,
    content_type character varying(100) NOT NULL,
    contenu oid NOT NULL,
    depose_at timestamp(6) with time zone NOT NULL,
    depose_par character varying(160),
    nom_fichier character varying(200) NOT NULL,
    taille bigint NOT NULL,
    dossier_id uuid NOT NULL,
    CONSTRAINT dossier_pieces_categorie_check CHECK (((categorie)::text = ANY ((ARRAY['PIECE_IDENTITE'::character varying, 'CV'::character varying, 'DIPLOME'::character varying, 'CONTRAT'::character varying, 'PHOTO'::character varying, 'AUTRE'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.dossiers_personnel (
    id uuid NOT NULL,
    adresse character varying(300),
    created_at timestamp(6) with time zone NOT NULL,
    created_by character varying(160),
    date_entree date,
    date_naissance date,
    date_sortie date,
    email character varying(160),
    etat_civil character varying(30),
    fonction character varying(120),
    grade character varying(80),
    lieu_naissance character varying(120),
    matricule character varying(40) NOT NULL,
    motif_sortie character varying(300),
    nationalite character varying(60),
    niveau_etudes character varying(80),
    nom character varying(80) NOT NULL,
    nombre_enfants integer,
    observations character varying(2000),
    piece_numero character varying(60),
    piece_type character varying(60),
    postnom character varying(80),
    prenom character varying(80),
    sexe character varying(1),
    statut character varying(12) NOT NULL,
    telephone character varying(30),
    type character varying(20) NOT NULL,
    updated_at timestamp(6) with time zone,
    updated_by character varying(160),
    urgence_nom character varying(120),
    urgence_telephone character varying(30),
    agent_id uuid,
    CONSTRAINT dossiers_personnel_statut_check CHECK (((statut)::text = ANY ((ARRAY['ACTIF'::character varying, 'SUSPENDU'::character varying, 'SORTI'::character varying])::text[]))),
    CONSTRAINT dossiers_personnel_type_check CHECK (((type)::text = ANY ((ARRAY['AGENT_ONIP'::character varying, 'RECRUE_CAMPAGNE'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.etats_paie (
    id uuid NOT NULL,
    calcule_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    created_by character varying(160),
    mois date NOT NULL,
    paye_at timestamp(6) with time zone,
    paye_par character varying(160),
    rejet_motif character varying(500),
    soumis_at timestamp(6) with time zone,
    soumis_par character varying(160),
    statut character varying(12) NOT NULL,
    valide_at timestamp(6) with time zone,
    valide_par character varying(160),
    CONSTRAINT etats_paie_statut_check CHECK (((statut)::text = ANY ((ARRAY['BROUILLON'::character varying, 'SOUMIS'::character varying, 'VALIDE'::character varying, 'PAYE'::character varying])::text[])))
);

CREATE TABLE IF NOT EXISTS public.lignes_paie (
    id uuid NOT NULL,
    alerte character varying(300),
    detail_calcul character varying(300),
    detail_retenues character varying(500),
    devise character varying(3) NOT NULL,
    libelle character varying(200) NOT NULL,
    montant_base numeric(14,2) NOT NULL,
    motif_ajustement character varying(300),
    paiement character varying(200),
    primes numeric(14,2) NOT NULL,
    quantite numeric(12,4),
    retenues_legales numeric(14,2) NOT NULL,
    retenues_manuelles numeric(14,2) NOT NULL,
    taux numeric(14,2),
    campagne_id uuid,
    contrat_id uuid,
    dossier_id uuid NOT NULL,
    etat_id uuid NOT NULL
);

CREATE TABLE IF NOT EXISTS public.paie_journal (
    id uuid NOT NULL,
    action character varying(500) NOT NULL,
    at timestamp(6) with time zone NOT NULL,
    etat_id uuid,
    par character varying(160)
);

CREATE TABLE IF NOT EXISTS public.retenues_paie (
    id uuid NOT NULL,
    actif boolean NOT NULL,
    cible character varying(20) NOT NULL,
    libelle character varying(80) NOT NULL,
    taux numeric(6,3) NOT NULL,
    CONSTRAINT retenues_paie_cible_check CHECK (((cible)::text = ANY ((ARRAY['TOUS'::character varying, 'AGENT_ONIP'::character varying, 'RECRUE_CAMPAGNE'::character varying])::text[])))
);

-- 4. Clés primaires, contraintes d'unicité puis clés étrangères

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'attendances_pkey') THEN
    ALTER TABLE public.attendances ADD CONSTRAINT attendances_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'baremes_campagne_pkey') THEN
    ALTER TABLE public.baremes_campagne ADD CONSTRAINT baremes_campagne_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'campagne_membres_pkey') THEN
    ALTER TABLE public.campagne_membres ADD CONSTRAINT campagne_membres_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'campagne_zones_pkey') THEN
    ALTER TABLE public.campagne_zones ADD CONSTRAINT campagne_zones_pkey PRIMARY KEY (campagne_id, zone_id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'campagnes_pkey') THEN
    ALTER TABLE public.campagnes ADD CONSTRAINT campagnes_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'conges_pkey') THEN
    ALTER TABLE public.conges ADD CONSTRAINT conges_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'contrats_pkey') THEN
    ALTER TABLE public.contrats ADD CONSTRAINT contrats_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'dossier_journal_pkey') THEN
    ALTER TABLE public.dossier_journal ADD CONSTRAINT dossier_journal_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'dossier_paie_pkey') THEN
    ALTER TABLE public.dossier_paie ADD CONSTRAINT dossier_paie_pkey PRIMARY KEY (dossier_id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'dossier_pieces_pkey') THEN
    ALTER TABLE public.dossier_pieces ADD CONSTRAINT dossier_pieces_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'dossiers_personnel_pkey') THEN
    ALTER TABLE public.dossiers_personnel ADD CONSTRAINT dossiers_personnel_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'etats_paie_pkey') THEN
    ALTER TABLE public.etats_paie ADD CONSTRAINT etats_paie_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lignes_paie_pkey') THEN
    ALTER TABLE public.lignes_paie ADD CONSTRAINT lignes_paie_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'paie_journal_pkey') THEN
    ALTER TABLE public.paie_journal ADD CONSTRAINT paie_journal_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'retenues_paie_pkey') THEN
    ALTER TABLE public.retenues_paie ADD CONSTRAINT retenues_paie_pkey PRIMARY KEY (id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uk42ltemoj7sei9sxeykdlexusg') THEN
    ALTER TABLE public.campagne_membres ADD CONSTRAINT uk42ltemoj7sei9sxeykdlexusg UNIQUE (campagne_id, agent_id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uk8843bv6j8u1ywr1v2fge118ao') THEN
    ALTER TABLE public.contrats ADD CONSTRAINT uk8843bv6j8u1ywr1v2fge118ao UNIQUE (numero);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ukdas7olplh8ogj7br7lpmcwwel') THEN
    ALTER TABLE public.dossiers_personnel ADD CONSTRAINT ukdas7olplh8ogj7br7lpmcwwel UNIQUE (agent_id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uknvv7i3phcx3i2ofaqlma6fawo') THEN
    ALTER TABLE public.dossiers_personnel ADD CONSTRAINT uknvv7i3phcx3i2ofaqlma6fawo UNIQUE (matricule);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ukpviup5jc88divlrg2elog7jp8') THEN
    ALTER TABLE public.etats_paie ADD CONSTRAINT ukpviup5jc88divlrg2elog7jp8 UNIQUE (mois);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uks0rpnd3e6gmfv3xn42cneqi9n') THEN
    ALTER TABLE public.attendances ADD CONSTRAINT uks0rpnd3e6gmfv3xn42cneqi9n UNIQUE (agent_id, jour);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk1g6u1d5jlj5c3ss13g5en298') THEN
    ALTER TABLE public.lignes_paie ADD CONSTRAINT fk1g6u1d5jlj5c3ss13g5en298 FOREIGN KEY (contrat_id) REFERENCES public.contrats(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk34adxu2l2ahw1osjshwwx1hxt') THEN
    ALTER TABLE public.lignes_paie ADD CONSTRAINT fk34adxu2l2ahw1osjshwwx1hxt FOREIGN KEY (campagne_id) REFERENCES public.campagnes(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk3rnp05gljbjl64gkbn4iqttg6') THEN
    ALTER TABLE public.lignes_paie ADD CONSTRAINT fk3rnp05gljbjl64gkbn4iqttg6 FOREIGN KEY (etat_id) REFERENCES public.etats_paie(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk3tsg4es3t1fbum3m50b9u6h17') THEN
    ALTER TABLE public.campagne_zones ADD CONSTRAINT fk3tsg4es3t1fbum3m50b9u6h17 FOREIGN KEY (zone_id) REFERENCES public.zones(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk7mjctumsi79q7l3le9hk5drnc') THEN
    ALTER TABLE public.contrats ADD CONSTRAINT fk7mjctumsi79q7l3le9hk5drnc FOREIGN KEY (campagne_id) REFERENCES public.campagnes(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk8xvb1mrmqq135w1sy987qv6xg') THEN
    ALTER TABLE public.campagne_membres ADD CONSTRAINT fk8xvb1mrmqq135w1sy987qv6xg FOREIGN KEY (agent_id) REFERENCES public.agents(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkef36bgdspuo7wlxe6j0gjg3y4') THEN
    ALTER TABLE public.dossiers_personnel ADD CONSTRAINT fkef36bgdspuo7wlxe6j0gjg3y4 FOREIGN KEY (agent_id) REFERENCES public.agents(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkf1v1fd3m8f0i8bg8x958ukbns') THEN
    ALTER TABLE public.baremes_campagne ADD CONSTRAINT fkf1v1fd3m8f0i8bg8x958ukbns FOREIGN KEY (campagne_id) REFERENCES public.campagnes(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkfsod1ubxigru4t20qwxqwklqf') THEN
    ALTER TABLE public.conges ADD CONSTRAINT fkfsod1ubxigru4t20qwxqwklqf FOREIGN KEY (dossier_id) REFERENCES public.dossiers_personnel(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkg79xhqwv6o0frf4nf658j9l4i') THEN
    ALTER TABLE public.campagne_zones ADD CONSTRAINT fkg79xhqwv6o0frf4nf658j9l4i FOREIGN KEY (campagne_id) REFERENCES public.campagnes(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkjivg9aalyt7iopj2atfrmwi41') THEN
    ALTER TABLE public.campagne_membres ADD CONSTRAINT fkjivg9aalyt7iopj2atfrmwi41 FOREIGN KEY (campagne_id) REFERENCES public.campagnes(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkl1kx746ohep75dueu3njtw68y') THEN
    ALTER TABLE public.contrats ADD CONSTRAINT fkl1kx746ohep75dueu3njtw68y FOREIGN KEY (dossier_id) REFERENCES public.dossiers_personnel(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkl7e8er4pyew6p94q4y8qm82lx') THEN
    ALTER TABLE public.lignes_paie ADD CONSTRAINT fkl7e8er4pyew6p94q4y8qm82lx FOREIGN KEY (dossier_id) REFERENCES public.dossiers_personnel(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkr6mu6yxnona74kim9ykep08iw') THEN
    ALTER TABLE public.attendances ADD CONSTRAINT fkr6mu6yxnona74kim9ykep08iw FOREIGN KEY (agent_id) REFERENCES public.agents(id);
  END IF;
END $$;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fkry4txis48pgyed7w6dv36co3') THEN
    ALTER TABLE public.dossier_pieces ADD CONSTRAINT fkry4txis48pgyed7w6dv36co3 FOREIGN KEY (dossier_id) REFERENCES public.dossiers_personnel(id);
  END IF;
END $$;

COMMIT;
