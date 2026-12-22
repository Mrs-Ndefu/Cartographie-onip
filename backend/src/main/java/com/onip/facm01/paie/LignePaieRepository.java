package com.onip.facm01.paie;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LignePaieRepository extends JpaRepository<LignePaie, UUID> {

    List<LignePaie> findByEtat_Id(UUID etatId);

    List<LignePaie> findByDossier_Id(UUID dossierId);

    void deleteByEtat_Id(UUID etatId);
}
