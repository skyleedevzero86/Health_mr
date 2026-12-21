package com.sleekydz86.finance.parking;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ParkingIncidentRepository extends JpaRepository<ParkingIncidentEntity, Long> {

    boolean existsByPassIdAndIncidentType(Long passId, String incidentType);
}
