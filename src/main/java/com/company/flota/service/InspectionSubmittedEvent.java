package com.company.flota.service;

import com.company.flota.entity.VehicleInspection;

import java.util.ArrayList;
import java.util.List;

/**
 * Se publica cuando un conductor entrega un parte que no queda aprobado solo: algo del checklist está mal o ha
 * anotado daños, así que espera la revisión de un administrador. Quien lo escucha, después de confirmarse la
 * transacción, avisa por push a los administradores y a los encargados. Lleva los datos ya copiados y no la entidad:
 * el aviso se envía en otro hilo, sin sesión de base de datos.
 *
 * issues usa las mismas palabras que la app y el panel web.
 */
public record InspectionSubmittedEvent(
        Long inspectionId,
        String licensePlate,
        String driverUsername,
        List<String> issues
) {

    public InspectionSubmittedEvent {
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    /** El evento de un parte recién guardado; el vehículo y el conductor deben estar cargados. */
    public static InspectionSubmittedEvent from(VehicleInspection inspection) {
        List<String> issues = new ArrayList<>();
        if (inspection.getDamagesReported() != null && !inspection.getDamagesReported().isBlank()) {
            issues.add("Daños reportados");
        }
        if (Boolean.FALSE.equals(inspection.getTiresOk())) {
            issues.add("Neumáticos mal");
        }
        if (Boolean.FALSE.equals(inspection.getLightsOk())) {
            issues.add("Luces mal");
        }
        if (Boolean.FALSE.equals(inspection.getBeaconV16Present())) {
            issues.add("Sin baliza V16");
        }
        return new InspectionSubmittedEvent(
                inspection.getId(),
                inspection.getVehicle().getLicensePlate(),
                inspection.getDriver().getUsername(),
                issues);
    }
}
