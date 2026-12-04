package com.company.flota.controller;

import com.company.flota.dto.VehicleResponse;
import com.company.flota.dto.VehicleStatusRequest;
import com.company.flota.service.VehicleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Bajo /api/v1/admin: SecurityConfig lo reserva al rol ADMIN. */
@Tag(name = "Administración", description = "Operaciones reservadas al rol ADMIN")
@RestController
@RequestMapping("/api/v1/admin/vehicles")
@RequiredArgsConstructor
public class AdminVehicleController {

    private final VehicleService vehicleService;

    /** Cambia el estado de un vehículo, p. ej. de MAINTENANCE a AVAILABLE cuando ya está reparado. */
    @Operation(summary = "Cambia el estado de un vehículo",
            description = "Por ejemplo de MAINTENANCE a AVAILABLE cuando ya está reparado.")
    @PatchMapping("/{id}/status")
    public ResponseEntity<VehicleResponse> changeStatus(
            @PathVariable Long id,
            @Valid @RequestBody VehicleStatusRequest request
    ) {
        return ResponseEntity.ok(VehicleResponse.from(
                vehicleService.changeVehicleStatus(id, request.toVehicleStatus())));
    }
}
