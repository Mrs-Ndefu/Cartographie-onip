package com.onip.facm01.personnel;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DossierRepository extends JpaRepository<Dossier, UUID> {

    Optional<Dossier> findByMatriculeIgnoreCase(String matricule);

    Optional<Dossier> findByAgent_Id(UUID agentId);

    boolean existsByAgent_Id(UUID agentId);

    List<Dossier> findByAgentIsNull();

    long countByTypeAndStatut(TypePersonnel type, StatutPersonnel statut);

    @Query("select d.matricule from Dossier d where upper(d.matricule) like upper(concat(:prefixe, '%'))")
    List<String> matriculesCommencantPar(String prefixe);
}
