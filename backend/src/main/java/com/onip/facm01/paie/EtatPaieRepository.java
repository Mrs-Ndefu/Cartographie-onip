package com.onip.facm01.paie;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EtatPaieRepository extends JpaRepository<EtatPaie, UUID> {

    Optional<EtatPaie> findByMois(LocalDate mois);

    List<EtatPaie> findAllByOrderByMoisDesc();

    long countByStatut(StatutPaie statut);
}
