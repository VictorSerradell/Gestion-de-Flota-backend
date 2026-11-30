package com.company.nopar.push;

import com.company.nopar.entity.User;
import com.company.nopar.service.InspectionSubmittedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@ExtendWith(MockitoExtension.class)
class InspectionPushListenerTest {

    private final InspectionSubmittedEvent event = new InspectionSubmittedEvent(
            31L, "1234ABC", "pedro", List.of("Daños reportados"));

    @Mock
    private PushService pushService;

    @InjectMocks
    private InspectionPushListener listener;

    @Test
    void givenAnInspectionWithIssues_whenTheEventArrives_thenOnlyAdminsAndManagersAreNotified() {
        listener.onInspectionSubmitted(event);

        verify(pushService).notifyRoles(eq(List.of(User.Role.ADMIN, User.Role.MANAGER)), argThat(notification ->
                "Parte con avisos".equals(notification.title())
                        && "inspection".equals(notification.data().get("type"))
                        && "31".equals(notification.data().get("inspectionId"))));
        verifyNoMoreInteractions(pushService);
    }

    @Test
    void driversAreNeverAmongTheRecipients() {
        assertThat(InspectionPushListener.RECIPIENT_ROLES).doesNotContain(User.Role.DRIVER);
    }

    @Test
    void givenTheSendingFails_whenTheEventArrives_thenItDoesNotPropagate() {
        doThrow(new IllegalStateException("sin red")).when(pushService).notifyRoles(any(), any());

        assertThatCode(() -> listener.onInspectionSubmitted(event)).doesNotThrowAnyException();
    }

    @Test
    void theListenerRunsInTheBackgroundAndOnlyAfterTheInspectionIsCommitted() throws Exception {
        var method = InspectionPushListener.class.getMethod("onInspectionSubmitted", InspectionSubmittedEvent.class);

        assertThat(method.getAnnotation(Async.class)).isNotNull();
        assertThat(method.getAnnotation(TransactionalEventListener.class).phase())
                .isEqualTo(TransactionPhase.AFTER_COMMIT);
    }
}
