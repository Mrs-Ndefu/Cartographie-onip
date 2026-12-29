-- Arrivée différée dans une campagne : la personne finit encore une autre campagne au début de
-- celle-ci et n'y compte (paie, foyers, présences) qu'à partir du lendemain de sa fin.
ALTER TABLE campagne_membres ADD COLUMN IF NOT EXISTS date_arrivee date;
