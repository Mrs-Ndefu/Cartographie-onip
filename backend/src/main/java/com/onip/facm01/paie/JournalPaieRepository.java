package com.onip.facm01.paie;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JournalPaieRepository extends JpaRepository<JournalPaie, UUID> {

    List<JournalPaie> findTop100ByEtatIdOrderByAtDesc(UUID etatId);

    List<JournalPaie> findTop300ByOrderByAtDesc();
}
