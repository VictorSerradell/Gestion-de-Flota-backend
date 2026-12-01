package com.company.nopar.service;

import com.company.nopar.entity.ShiftAssignment;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.repository.ShiftAssignmentRepository;
import com.company.nopar.repository.VehicleInspectionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lo que hoy necesita la atención de los encargados, calculado en el momento (sin guardar nada):
 *
 * - Conductores con turno hoy que aún no han hecho el parte. Se avisa pasada la hora de la ola más una gracia
 *   (15 minutos por defecto); si el turno se añadió más tarde que la ola, la gracia cuenta desde que se añadió.
 * - Furgonetas sin devolver: partes de hoy sin cerrar cuya furgoneta sigue en uso, a partir de una hora (20:00 por
 *   defecto). Una devuelta, o una rechazada y en mantenimiento, no sale.
 *
 * Lo usan el endpoint de alertas de la app y los recordatorios por push, para que las dos cosas digan lo mismo.
 * Los dos criterios se configuran con application.inspection.reminders.missing-grace-minutes y
 * application.inspection.reminders.unreturned-after.
 */
@Service
public class AttentionService {

    private final ShiftAssignmentRepository shifts;
    private final VehicleInspectionRepository inspections;
    private final Clock clock;
    private final long graceMinutes;
    private final LocalTime unreturnedAfter;

    public AttentionService(
            ShiftAssignmentRepository shifts,
            VehicleInspectionRepository inspections,
            Clock clock,
            @Value("${application.inspection.reminders.missing-grace-minutes:15}") int graceMinutes,
            @Value("${application.inspection.reminders.unreturned-after:20:00}") String unreturnedAfter) {
        this.shifts = shifts;
        this.inspections = inspections;
        this.clock = clock;
        this.graceMinutes = graceMinutes;
        this.unreturnedAfter = LocalTime.parse(unreturnedAfter);
    }

    /** Un turno de hoy cuyo conductor aún no ha hecho el parte, pasada la hora de aviso. */
    public record MissingInspection(
            Long shiftId, Long driverId, String driverUsername, String licensePlate, String waveName,
            LocalTime waveStartTime) {}

    /** Un parte de hoy sin devolver cuya furgoneta sigue en uso. */
    public record UnreturnedVehicle(
            Long inspectionId, Long driverId, String driverUsername, String licensePlate, LocalDateTime since) {}

    public record Snapshot(List<MissingInspection> missingInspections, List<UnreturnedVehicle> unreturnedVehicles) {}

    @Transactional(readOnly = true)
    public Snapshot snapshot() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        LocalDateTime dayStart = today.atStartOfDay();
        LocalDateTime nextDayStart = dayStart.plusDays(1);
        return new Snapshot(
                missingInspections(now, today, dayStart, nextDayStart),
                unreturnedVehicles(now, dayStart, nextDayStart));
    }

    private List<MissingInspection> missingInspections(
            LocalDateTime now, LocalDate today, LocalDateTime dayStart, LocalDateTime nextDayStart) {
        List<ShiftAssignment> due = shifts.findInRange(today, today).stream()
                .filter(shift -> !dueAt(shift, today).isAfter(now))
                .toList();
        if (due.isEmpty()) {
            return List.of();
        }
        Set<Long> driversWithParte = new HashSet<>(inspections.findDriverIdsWithInspectionBetween(dayStart, nextDayStart));
        return due.stream()
                .filter(shift -> !driversWithParte.contains(shift.getDriver().getId()))
                .map(shift -> new MissingInspection(
                        shift.getId(),
                        shift.getDriver().getId(),
                        shift.getDriver().getUsername(),
                        shift.getVehicle().getLicensePlate(),
                        shift.getWave().getName(),
                        shift.getWave().getStartTime()))
                .toList();
    }

    /** Cuándo toca avisar: la hora de la ola, o la de creación del turno si fue después, más la gracia. */
    private LocalDateTime dueAt(ShiftAssignment shift, LocalDate today) {
        LocalDateTime waveStart = today.atTime(shift.getWave().getStartTime());
        LocalDateTime base = shift.getCreatedAt() != null && shift.getCreatedAt().isAfter(waveStart)
                ? shift.getCreatedAt()
                : waveStart;
        return base.plusMinutes(graceMinutes);
    }

    private List<UnreturnedVehicle> unreturnedVehicles(
            LocalDateTime now, LocalDateTime dayStart, LocalDateTime nextDayStart) {
        if (now.toLocalTime().isBefore(unreturnedAfter)) {
            return List.of();
        }
        return inspections.findOpenBetween(dayStart, nextDayStart, Vehicle.VehicleStatus.IN_USE).stream()
                .map(AttentionService::toUnreturned)
                .toList();
    }

    private static UnreturnedVehicle toUnreturned(VehicleInspection inspection) {
        return new UnreturnedVehicle(
                inspection.getId(),
                inspection.getDriver().getId(),
                inspection.getDriver().getUsername(),
                inspection.getVehicle().getLicensePlate(),
                inspection.getInspectionDate());
    }
}
