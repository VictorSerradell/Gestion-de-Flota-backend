package com.company.flota.config;

import com.company.flota.service.InspectionReminderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cada pocos minutos envía los recordatorios de partes pendientes: a quien no ha hecho el parte de hoy y a quien no ha
 * devuelto la furgoneta (ver {@link InspectionReminderService}).
 *
 * La frecuencia se configura con application.inspection.reminders.cron (6 campos, segundos incluidos; por defecto,
 * cada 5 minutos) y application.inspection.reminders.zone; con el cron "-" queda desactivado. Si varias instancias de
 * la aplicación lo ejecutan a la vez no pasa nada: cada recordatorio se anota antes de enviarse y la restricción única
 * de la base de datos impide repetirlo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InspectionReminders {

    private final InspectionReminderService reminderService;

    @Scheduled(cron = "${application.inspection.reminders.cron:0 */5 * * * *}",
            zone = "${application.inspection.reminders.zone:Europe/Madrid}")
    public void sendReminders() {
        try {
            int sent = reminderService.sendDueReminders();
            if (sent > 0) {
                log.info("Recordatorios de partes: {} push enviado(s)", sent);
            }
        } catch (RuntimeException e) {
            log.error("Fallo al enviar los recordatorios de partes", e);
        }
    }
}
