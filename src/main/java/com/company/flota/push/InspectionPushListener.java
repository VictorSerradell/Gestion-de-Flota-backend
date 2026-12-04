package com.company.flota.push;

import com.company.flota.entity.User;
import com.company.flota.service.InspectionSubmittedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * Avisa a los administradores y a los encargados cuando llega un parte con avisos (daños o algo mal en el checklist).
 * Igual que con las llamadas de ola, se ejecuta cuando la transacción ya se ha confirmado (no se avisa de un parte
 * que se deshizo) y en otro hilo, para que el conductor no espere a Firebase. Un fallo aquí solo se anota en el log:
 * el parte ya está guardado y aparece en la app al abrirla.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InspectionPushListener {

    /** A quién se avisa: quien revisa partes y quien dirige las olas. Los conductores no. */
    static final List<User.Role> RECIPIENT_ROLES = List.of(User.Role.ADMIN, User.Role.MANAGER);

    private final PushService pushService;

    @Async("applicationTaskExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onInspectionSubmitted(InspectionSubmittedEvent event) {
        try {
            pushService.notifyRoles(RECIPIENT_ROLES, PushNotification.forInspection(event));
        } catch (RuntimeException e) {
            log.warn("No se pudo enviar la notificación del parte {}: {}", event.inspectionId(), e.toString());
        }
    }
}
