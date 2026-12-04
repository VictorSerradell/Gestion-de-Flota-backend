package com.company.flota.repository;

import com.company.flota.entity.VehicleReturn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface VehicleReturnRepository extends JpaRepository<VehicleReturn, Long> {
}
