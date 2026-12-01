package com.company.nopar.dto;

import com.company.nopar.service.AttentionService;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Lo que hoy necesita la atención de los encargados: conductores con turno que aún no han hecho el parte y
 * furgonetas con el parte sin cerrar a última hora. No expone ids de usuarios.
 */
public record AttentionResponse(
        List<MissingInspectionItem> missingInspections,
        List<UnreturnedVehicleItem> unreturnedVehicles
) {

    public record MissingInspectionItem(
            Long shiftId, String driverUsername, String licensePlate, String waveName, LocalTime waveStartTime) {}

    public record UnreturnedVehicleItem(
            Long inspectionId, String driverUsername, String licensePlate, LocalDateTime since) {}

    public static AttentionResponse from(AttentionService.Snapshot snapshot) {
        return new AttentionResponse(
                snapshot.missingInspections().stream()
                        .map(m -> new MissingInspectionItem(
                                m.shiftId(), m.driverUsername(), m.licensePlate(), m.waveName(), m.waveStartTime()))
                        .toList(),
                snapshot.unreturnedVehicles().stream()
                        .map(u -> new UnreturnedVehicleItem(
                                u.inspectionId(), u.driverUsername(), u.licensePlate(), u.since()))
                        .toList());
    }
}
