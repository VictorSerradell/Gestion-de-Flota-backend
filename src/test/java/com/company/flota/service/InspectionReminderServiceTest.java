package com.company.flota.service;

import com.company.flota.entity.ReminderSent;
import com.company.flota.entity.User;
import com.company.flota.push.PushNotification;
import com.company.flota.push.PushService;
import com.company.flota.repository.ReminderSentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InspectionReminderServiceTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    @Mock
    private AttentionService attentionService;

    @Mock
    private ReminderSentRepository reminders;

    @Mock
    private PushService pushService;

    private final Clock clock =
            Clock.fixed(LocalDateTime.of(TODAY, LocalTime.of(20, 5)).atZone(MADRID).toInstant(), MADRID);

    // ------------------------------------------------------------ conductores sin parte

    @Test
    void givenAMissingInspection_whenSend_thenPushesTheDriverOnceAndRecordsItBeforeSending() {
        givenSnapshot(List.of(missing(11L, 7L, "1234ABC")), List.of());

        int sent = service().sendDueReminders();

        assertThat(sent).isEqualTo(1);
        InOrder order = inOrder(reminders, pushService);
        order.verify(reminders).saveAndFlush(argThat(r -> r.getKind() == ReminderSent.Kind.MISSING_INSPECTION
                && r.getRefId().equals(11L) && r.getWorkDate().equals(TODAY) && r.getSentAt() != null));
        order.verify(pushService).notifyUser(7L, PushNotification.forMissingInspection("1234ABC"));
    }

    @Test
    void givenTheReminderWasAlreadySent_whenSend_thenNoSecondPush() {
        givenSnapshot(List.of(missing(11L, 7L, "1234ABC")), List.of());
        when(reminders.existsByKindAndRefIdAndWorkDate(ReminderSent.Kind.MISSING_INSPECTION, 11L, TODAY)).thenReturn(true);

        int sent = service().sendDueReminders();

        assertThat(sent).isZero();
        verify(reminders, never()).saveAndFlush(any());
        verifyNoInteractions(pushService);
    }

    @Test
    void givenADuplicateKeyOnInsert_whenSend_thenSkipsWithoutPushing() {
        // otra instancia (o el tick anterior) ganó la carrera: la restricción única lo detiene
        givenSnapshot(List.of(missing(11L, 7L, "1234ABC")), List.of());
        when(reminders.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate key"));

        int sent = service().sendDueReminders();

        assertThat(sent).isZero();
        verifyNoInteractions(pushService);
    }

    @Test
    void givenThePushFailsForOneDriver_whenSend_thenTheRestStillGoOut() {
        givenSnapshot(List.of(missing(11L, 7L, "1234ABC"), missing(12L, 8L, "5678DEF")), List.of());
        doThrow(new IllegalStateException("fcm caído")).when(pushService).notifyUser(eq(7L), any());

        int sent = service().sendDueReminders();

        assertThat(sent).isEqualTo(1);
        verify(pushService).notifyUser(8L, PushNotification.forMissingInspection("5678DEF"));
    }

    // ------------------------------------------------------------ furgonetas sin devolver

    @Test
    void givenUnreturnedVehicles_whenSend_thenEachDriverGetsAPushAndStaffOneSummary() {
        givenSnapshot(List.of(), List.of(unreturned(41L, 7L, "pedro", "1234ABC"), unreturned(42L, 8L, "ana", "5678DEF")));

        int sent = service().sendDueReminders();

        assertThat(sent).isEqualTo(3);
        verify(pushService).notifyUser(7L, PushNotification.forUnreturnedVehicle());
        verify(pushService).notifyUser(8L, PushNotification.forUnreturnedVehicle());
        verify(pushService).notifyRoles(List.of(User.Role.ADMIN, User.Role.MANAGER),
                PushNotification.forUnreturnedSummary(List.of("1234ABC (pedro)", "5678DEF (ana)")));
        verify(reminders).saveAndFlush(argThat(r -> r.getKind() == ReminderSent.Kind.UNRETURNED_VEHICLE
                && r.getRefId().equals(41L)));
        verify(reminders).saveAndFlush(argThat(r -> r.getKind() == ReminderSent.Kind.UNRETURNED_SUMMARY
                && r.getRefId().equals(0L) && r.getWorkDate().equals(TODAY)));
    }

    @Test
    void givenTheSummaryWasAlreadySentToday_whenSend_thenOnlyTheDriversAreReminded() {
        givenSnapshot(List.of(), List.of(unreturned(41L, 7L, "pedro", "1234ABC")));
        // Con stubs estrictos, una llamada con otros argumentos a un método ya stubeado es un error: el aviso al
        // conductor (UNRETURNED_VEHICLE) también se consulta, y hoy no se había enviado
        when(reminders.existsByKindAndRefIdAndWorkDate(ReminderSent.Kind.UNRETURNED_VEHICLE, 41L, TODAY)).thenReturn(false);
        when(reminders.existsByKindAndRefIdAndWorkDate(ReminderSent.Kind.UNRETURNED_SUMMARY, 0L, TODAY)).thenReturn(true);

        int sent = service().sendDueReminders();

        assertThat(sent).isEqualTo(1);
        verify(pushService).notifyUser(7L, PushNotification.forUnreturnedVehicle());
        verify(pushService, never()).notifyRoles(any(), any());
    }

    @Test
    void givenNothingPending_whenSend_thenNoPushAndNoSummary() {
        givenSnapshot(List.of(), List.of());

        int sent = service().sendDueReminders();

        assertThat(sent).isZero();
        verifyNoInteractions(pushService, reminders);
    }

    // ------------------------------------------------------------ ayudas

    private InspectionReminderService service() {
        return new InspectionReminderService(attentionService, reminders, pushService, clock);
    }

    private void givenSnapshot(List<AttentionService.MissingInspection> missing,
                               List<AttentionService.UnreturnedVehicle> unreturned) {
        when(attentionService.snapshot()).thenReturn(new AttentionService.Snapshot(missing, unreturned));
    }

    private static AttentionService.MissingInspection missing(Long shiftId, Long driverId, String plate) {
        return new AttentionService.MissingInspection(shiftId, driverId, "conductor" + driverId, plate, "Ola 1", LocalTime.of(9, 30));
    }

    private static AttentionService.UnreturnedVehicle unreturned(Long inspectionId, Long driverId, String username, String plate) {
        return new AttentionService.UnreturnedVehicle(inspectionId, driverId, username, plate, TODAY.atTime(9, 50));
    }
}
