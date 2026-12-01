package com.company.nopar.config;

import com.company.nopar.service.InspectionReminderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InspectionRemindersTest {

    @Mock
    private InspectionReminderService reminderService;

    @Test
    void givenTheTickRuns_whenSendReminders_thenTheServiceIsCalled() {
        when(reminderService.sendDueReminders()).thenReturn(2);

        new InspectionReminders(reminderService).sendReminders();

        verify(reminderService).sendDueReminders();
    }

    @Test
    void givenTheServiceFails_whenSendReminders_thenTheTickDoesNotThrow() {
        // una excepción que escapase al planificador no pararía el job, pero ensuciaría el log con cada tick
        when(reminderService.sendDueReminders()).thenThrow(new IllegalStateException("base de datos caída"));

        new InspectionReminders(reminderService).sendReminders();

        verify(reminderService).sendDueReminders();
    }
}
