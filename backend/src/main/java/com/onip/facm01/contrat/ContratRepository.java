package com.onip.facm01.contrat;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface ContratRepository extends JpaRepository<Contrat, UUID> {

    List<Contrat> findByDossier_IdOrderByDateDebutDesc(UUID dossierId);

    List<Contrat> findByCampagne_Id(UUID campagneId);

    /** Contrats des personnes liées à ces comptes (dossier du personnel relié au compte). */
    List<Contrat> findByDossier_Agent_IdIn(java.util.Collection<UUID> agentIds);

    @Query("select c.numero from Contrat c where c.numero like concat(:prefixe, '%')")
    List<String> numerosCommencantPar(String prefixe);
}
