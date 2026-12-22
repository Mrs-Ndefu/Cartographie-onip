package com.onip.facm01.personnel;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PieceJointeRepository extends JpaRepository<PieceJointe, UUID> {

    /** Liste des pièces sans leur contenu (le fichier n'est lu qu'au téléchargement). */
    record Info(UUID id, CategoriePiece categorie, String nomFichier, String contentType, long taille,
                Instant deposeAt, String deposePar) {
        public String tailleLisible() {
            return taille < 1024 ? taille + " o" : taille < 1024 * 1024 ? (taille / 1024) + " Ko"
                    : String.format(java.util.Locale.FRANCE, "%.1f Mo", taille / 1024.0 / 1024.0);
        }
    }

    @Query("select new com.onip.facm01.personnel.PieceJointeRepository$Info(p.id, p.categorie, p.nomFichier, "
            + "p.contentType, p.taille, p.deposeAt, p.deposePar) from PieceJointe p where p.dossier.id = :dossierId order by p.deposeAt desc")
    List<Info> infos(UUID dossierId);

    @Query("select p.dossier.id, count(p) from PieceJointe p group by p.dossier.id")
    List<Object[]> compteParDossier();
}
