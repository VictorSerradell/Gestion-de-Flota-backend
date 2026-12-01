package com.company.nopar.service;

import com.company.nopar.entity.ReminderSent;
import com.company.nopar.entity.User;
import com.company.nopar.push.PushNotification;
import com.company.nopar.push.PushService;
import com.company.nopar.repository.ReminderSentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

/**
 * Los recordatorios push de los partes: al conductor que no ha hecho el parte de hoy, al que no ha devuelto la
 * furgoneta y, una vez al día, un resumen de las furgonetas sin devolver a administradores y encargados. Qué toca
 * recordar lo decide {@link AttentionService}, el mismo cálculo que ve la app.
 *
 * Cada recordatorio se envía a lo sumo una vez por día: primero se anota en {@code reminders_sent} (la restricción
 * única frena a dos ejecuciones simultáneas) y después se envía. Si el envío falla no se reintenta: es mejor no
 * avisar que avisar dos veces. A propósito no es transaccional: no se retiene una conexión mientras se espera a la red.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InspectionReminderService {

    private static final List<User.Role> STAFF = List.of(User.Role.ADMIN, User.Role.MANAGER);

    private final AttentionService attentionService;
    private final ReminderSentRepository reminders;
    private final PushService pushService;
    private final Clock clock;

    /** Envía los recordatorios que toca enviar ahora y devuelve cuántos push ha enviado. */
    public int sendDueReminders() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        AttentionService.Snapshot snapshot = attentionService.snapshot();
        int sent = 0;

        for (AttentionService.MissingInspection missing : snapshot.missingInspections()) {
            if (sendOnce(ReminderSent.Kind.MISSING_INSPECTION, missing.shiftId(), today, now,
                    () -> pushService.notifyUser(missing.driverId(), PushNotification.forMissingInspection(missing.licensePlate())))) {
                sent++;
            }
        }
        for (AttentionService.UnreturnedVehicle unreturned : snapshot.unreturnedVehicles()) {
            if (sendOnce(ReminderSent.Kind.UNRETURNED_VEHICLE, unreturned.inspectionId(), today, now,
                    () -> pushService.notifyUser(unreturned.driverId(), PushNotification.forUnreturnedVehicle()))) {
                sent++;
            }
        }
        if (!snapshot.unreturnedVehicles().isEmpty()) {
            List<String> lines = snapshot.unreturnedVehicles().stream()
                    .map(u -> u.licensePlate() + " (" + u.driverUsername() + ")")
                    .toList();
            if (sendOnce(ReminderSent.Kind.UNRETURNED_SUMMARY, 0L, today, now,
                    () -> pushService.notifyRoles(STAFF, PushNotification.forUnreturnedSummary(lines)))) {
                sent++;
            }
        }
        return sent;
    }

    /**
     * Anota y envía un recordatorio si hoy no se había enviado ya. Devuelve true si lo ha enviado. Un fallo del envío
     * se anota en el log y no corta el resto de recordatorios.
     */
    private boolean sendOnce(ReminderSent.Kind kind, Long refId, LocalDate today, LocalDateTime now, Runnable push) {
        try {
            if (reminders.existsByKindAndRefIdAndWorkDate(kind, refId, today)) {
                return false;
            }
            reminders.saveAndFlush(new ReminderSent(kind, refId, today, now));
        } catch (DataIntegrityViolationException e) {
            // otra ejecución anotó el mismo recordatorio un instante antes: ya lo envía ella
            return false;
        } catch (RuntimeException e) {
            log.warn("No se pudo anotar el recordatorio {} {}: {}", kind, refId, e.toString());
            return false;
        }
        try {
            push.run();
            return true;
        } catch (RuntimeException e) {
            log.warn("No se pudo enviar el recordatorio {} {}: {}", kind, refId, e.toString());
            return false;
        }
    }
}
