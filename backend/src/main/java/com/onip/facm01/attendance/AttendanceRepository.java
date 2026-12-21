package com.onip.facm01.attendance;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AttendanceRepository extends JpaRepository<Attendance, UUID> {

    boolean existsByAgent_Id(UUID agentId);

    Optional<Attendance> findByAgent_IdAndJour(UUID agentId, LocalDate jour);

    @Query("SELECT a FROM Attendance a WHERE a.agent.id IN :agentIds AND a.jour BETWEEN :from AND :to")
    List<Attendance> findForAgents(@Param("agentIds") Collection<UUID> agentIds,
                                   @Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Attendance> findByAgent_IdAndJourBetweenOrderByJourDesc(UUID agentId, LocalDate from, LocalDate to);
}
