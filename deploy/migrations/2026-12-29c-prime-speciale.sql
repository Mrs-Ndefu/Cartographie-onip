-- Prime spéciale : montant par jour fixé par catégorie dans la grille, et case cochée par le
-- DGA Tech sur les jours de présence.
-- Idempotent : peut être relancé sans risque. À appliquer après 2026-12-29b-roles-dga.sql.
-- L'application crée aussi ces colonnes au démarrage (Hibernate).
BEGIN;

ALTER TABLE baremes_campagne ADD COLUMN IF NOT EXISTS prime_speciale numeric(14,2);
ALTER TABLE attendances ADD COLUMN IF NOT EXISTS prime_speciale boolean NOT NULL DEFAULT false;
ALTER TABLE attendances ADD COLUMN IF NOT EXISTS prime_speciale_par varchar(200);

COMMIT;
