package com.onip.facm01.household;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HouseholdPhotoRepository extends JpaRepository<HouseholdPhoto, UUID> {

    List<HouseholdPhoto> findByHousehold_IdOrderByPosition(UUID householdId);

    void deleteByHousehold_Id(UUID householdId);

    // Rotation de chaque photo, par position, sans charger les octets.
    @org.springframework.data.jpa.repository.Query(
            "select p.rotation from HouseholdPhoto p where p.household.id = :id order by p.position")
    List<Integer> rotations(@org.springframework.data.repository.query.Param("id") UUID householdId);
}
