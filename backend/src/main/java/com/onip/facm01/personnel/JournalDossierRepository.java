package com.onip.facm01.personnel;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JournalDossierRepository extends JpaRepository<JournalDossier, UUID> {

    List<JournalDossier> findTop50ByDossierIdOrderByAtDesc(UUID dossierId);

    List<JournalDossier> findTop300ByOrderByAtDesc();
}
