-- Super admins principaux désignés par un principal (en plus de PRINCIPAL_SUPER_ADMIN).
ALTER TABLE agents ADD COLUMN IF NOT EXISTS super_admin_principal boolean NOT NULL DEFAULT false;

-- APK de l'application mobile importés depuis les Paramètres (fichiers dans APK_DIR).
CREATE TABLE IF NOT EXISTS applications_apk (
    id uuid PRIMARY KEY,
    fichier varchar(200) NOT NULL,
    nom_original varchar(255),
    version_name varchar(20) NOT NULL,
    version_code integer NOT NULL,
    taille bigint NOT NULL,
    sha256 varchar(64) NOT NULL,
    notes varchar(500),
    importe_par varchar(200),
    importe_le timestamp(6) with time zone NOT NULL,
    actif boolean NOT NULL
);
