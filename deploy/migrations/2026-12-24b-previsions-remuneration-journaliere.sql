-- Prévisions des campagnes et rémunération journalière des agents (réunion avec le DGA).
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-24-rh-paie-campagnes.sql.
-- L'application crée aussi ces colonnes au démarrage (Hibernate ddl-auto=update) : ce script
-- sert à préparer ou vérifier la base à l'avance.
BEGIN;

-- Campagne : nombre estimatif de ménages et estimation d'une autre structure (INS…).
ALTER TABLE campagnes ADD COLUMN IF NOT EXISTS menages_estimes integer;
ALTER TABLE campagnes ADD COLUMN IF NOT EXISTS estimation_externe integer;
ALTER TABLE campagnes ADD COLUMN IF NOT EXISTS source_estimation varchar(120);

-- Grille de rémunération : transport et prime journaliers (montant par jour = leur somme).
ALTER TABLE baremes_campagne ADD COLUMN IF NOT EXISTS transport numeric(14,2);
ALTER TABLE baremes_campagne ADD COLUMN IF NOT EXISTS prime numeric(14,2);

-- Contrat : décomposition reprise de la grille et extra journalier de l'agent (0 par défaut).
ALTER TABLE contrats ADD COLUMN IF NOT EXISTS transport numeric(14,2);
ALTER TABLE contrats ADD COLUMN IF NOT EXISTS prime numeric(14,2);
ALTER TABLE contrats ADD COLUMN IF NOT EXISTS extra numeric(14,2) DEFAULT 0 NOT NULL;
ALTER TABLE contrats ADD COLUMN IF NOT EXISTS extra_maj_le timestamp(6) with time zone;
ALTER TABLE contrats ADD COLUMN IF NOT EXISTS extra_maj_par varchar(160);

COMMIT;
