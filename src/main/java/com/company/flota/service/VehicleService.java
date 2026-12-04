package com.company.flota.service;

import com.company.flota.entity.Vehicle;
import com.company.flota.exception.DuplicateResourceException;
import com.company.flota.exception.ResourceInUseException;
import com.company.flota.exception.ResourceNotFoundException;
import com.company.flota.repository.ShiftAssignmentRepository;
import com.company.flota.repository.VehicleInspectionRepository;
import com.company.flota.repository.VehicleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional; // <--- Import correcto de Java

@Service
@RequiredArgsConstructor
public class VehicleService {

    private final VehicleRepository vehicleRepository;
    private final VehicleInspectionRepository inspectionRepository;
    private final ShiftAssignmentRepository shiftAssignmentRepository;

    @Transactional
    public Vehicle createVehicle(Vehicle vehicle) {
        // Validamos si ya existe una matrícula igual para evitar duplicados
        if (vehicleRepository.findByLicensePlate(vehicle.getLicensePlate()).isPresent()) {
            throw new DuplicateResourceException("Ya existe un vehículo con la matrícula: " + vehicle.getLicensePlate());
        }
        return vehicleRepository.save(vehicle);
    }

    @Transactional(readOnly = true)
    public Page<Vehicle> getAllVehicles(int page, int size) {
        // Orden fijo por matrícula (única e indexada): el cliente no elige por qué columna ordenar
        return vehicleRepository.findAll(PageRequest.of(page, size, Sort.by("licensePlate")));
    }

    @Transactional(readOnly = true)
    public Optional<Vehicle> getVehicleById(Long id) {
        return vehicleRepository.findById(id);
    }

    /** Corrección manual de los kilómetros por un administrador: es el único camino que permite bajarlos. */
    @Transactional
    public Vehicle updateVehicleKilometers(Long id, int newKilometers) {
        Vehicle vehicle = vehicleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vehículo no encontrado con ID: " + id));
        vehicle.setCurrentKilometers(newKilometers);
        return vehicleRepository.save(vehicle);
    }

    /** Cambio de estado decidido por un administrador (p. ej. devolver a AVAILABLE un vehículo ya reparado). */
    @Transactional
    public Vehicle changeVehicleStatus(Long id, Vehicle.VehicleStatus status) {
        Vehicle vehicle = vehicleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Vehículo no encontrado con ID: " + id));
        vehicle.setStatus(status);
        return vehicleRepository.save(vehicle);
    }

    /**
     * Red de seguridad nocturna: devuelve a AVAILABLE todos los vehículos que siguen IN_USE porque nadie los devolvió.
     * No toca MAINTENANCE ni DAMAGED. Devuelve cuántos vehículos cambió.
     */
    @Transactional
    public int releaseVehiclesInUse() {
        return vehicleRepository.updateStatus(Vehicle.VehicleStatus.IN_USE, Vehicle.VehicleStatus.AVAILABLE);
    }

    @Transactional
    public void deleteVehicle(Long id) {
        if (!vehicleRepository.existsById(id)) {
            throw new ResourceNotFoundException("Vehículo no encontrado con ID: " + id);
        }
        if (inspectionRepository.existsByVehicleId(id)) {
            throw new ResourceInUseException(
                    "No se puede eliminar el vehículo " + id + " porque tiene inspecciones registradas");
        }
        if (shiftAssignmentRepository.existsByVehicleId(id)) {
            throw new ResourceInUseException(
                    "No se puede eliminar el vehículo " + id + " porque tiene turnos asignados");
        }
        vehicleRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public Optional<Vehicle> findByLicensePlate(String licensePlate) {
        return vehicleRepository.findByLicensePlate(licensePlate);
    }
}