package com.onip.facm01.acces;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DemandeAccesChiffresRepository extends JpaRepository<DemandeAccesChiffres, UUID> {

    boolean existsByAgentIdAndStatut(UUID agentId, DemandeAccesChiffres.Statut statut);

    Optional<DemandeAccesChiffres> findFirstByAgentIdOrderByDemandeLeDesc(UUID agentId);

    List<DemandeAccesChiffres> findAllByOrderByDemandeLeDesc();

    long countByStatut(DemandeAccesChiffres.Statut statut);
}
