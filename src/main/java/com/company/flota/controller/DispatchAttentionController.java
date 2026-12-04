package com.company.flota.controller;

import com.company.flota.dto.AttentionResponse;
import com.company.flota.service.AttentionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Las alertas del día para los encargados y los administradores (SecurityConfig reserva /api/v1/dispatch a esos roles). */
@Tag(name = "Alertas (encargados)", description = "Partes que faltan y furgonetas sin devolver, para encargados y administradores")
@RestController
@RequestMapping("/api/v1/dispatch/attention")
@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
@RequiredArgsConstructor
public class DispatchAttentionController {

    private final AttentionService attentionService;

    @Operation(summary = "Qué necesita atención hoy",
            description = "Calculado en el momento. `missingInspections`: conductores con turno hoy que aún no han hecho el parte, pasados 15 minutos de la hora de su ola (o de que se añadió el turno). `unreturnedVehicles`: furgonetas cuyo parte de hoy sigue sin cerrar a partir de las 20:00 (configurable). Es solo informativo.")
    @GetMapping
    public ResponseEntity<AttentionResponse> getAttention() {
        return ResponseEntity.ok(AttentionResponse.from(attentionService.snapshot()));
    }
}
