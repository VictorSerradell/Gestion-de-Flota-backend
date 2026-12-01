package com.company.nopar.service;

import com.company.nopar.entity.ShiftAssignment;
import com.company.nopar.entity.User;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.entity.Wave;
import com.company.nopar.repository.ShiftAssignmentRepository;
import com.company.nopar.repository.VehicleInspectionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttentionServiceTest {

    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final LocalDateTime DAY_START = TODAY.atStartOfDay();
    private static final LocalDateTime NEXT_DAY_START = TODAY.plusDays(1).atStartOfDay();

    @Mock
    private ShiftAssignmentRepository shifts;

    @Mock
    private VehicleInspectionRepository inspections;

    // ------------------------------------------------------------ conductores sin parte

    @Test
    void givenNow0944_whenSnapshot_thenNobodyIsMissingYet() {
        when(shifts.findInRange(TODAY, TODAY)).thenReturn(List.of(shift(11L, 7L, "pedro", "1234ABC", "Ola 1", 9, 30, 1)));

        assertThat(serviceAt("09:44").snapshot().missingInspections()).isEmpty();
    }

    @Test
    void givenNow0945AndNoParte_whenSnapshot_thenTheDriverIsMissing() {
        when(shifts.findInRange(TODAY, TODAY)).thenReturn(List.of(shift(11L, 7L, "pedro", "1234ABC", "Ola 1", 9, 30, 1)));

        List<AttentionService.MissingInspection> missing = serviceAt("09:45").snapshot().missingInspections();

        assertThat(missing).containsExactly(new AttentionService.MissingInspection(
                11L, 7L, "pedro", "1234ABC", "Ola 1", LocalTime.of(9, 30)));
    }

    @Test
    void givenADriverWithAParteToday_whenSnapshot_thenNotMissing() {
        when(shifts.findInRange(TODAY, TODAY)).thenReturn(List.of(
                shift(11L, 7L, "pedro", "1234ABC", "Ola 1", 9, 30, 1),
                shift(12L, 8L, "ana", "5678DEF", "Ola 1", 9, 30, 1)));
        when(inspections.findDriverIdsWithInspectionBetween(DAY_START, NEXT_DAY_START)).thenReturn(List.of(7L));

        List<AttentionService.MissingInspection> missing = serviceAt("10:00").snapshot().missingInspections();

        assertThat(missing).extracting(AttentionService.MissingInspection::driverUsername).containsExactly("ana");
    }

    @Test
    void givenAShiftAddedAt1000_whenSnapshot_thenTheReminderWaitsFifteenMinutesFromItsCreation() {
        // la ola salió a las 09:30, pero el turno se añadió a las 10:00: no se avisa al instante
        ShiftAssignment late = shift(11L, 7L, "pedro", "1234ABC", "Ola 1", 9, 30, 0);
        late.setCreatedAt(TODAY.atTime(10, 0));
        when(shifts.findInRange(TODAY, TODAY)).thenReturn(List.of(late));

        assertThat(serviceAt("10:10").snapshot().missingInspections()).isEmpty();
        assertThat(serviceAt("10:15").snapshot().missingInspections()).hasSize(1);
    }

    @Test
    void givenNoShiftsToday_whenSnapshot_thenNothingIsMissingAndNoParteQuery() {
        when(shifts.findInRange(TODAY, TODAY)).thenReturn(List.of());

        assertThat(serviceAt("11:00").snapshot().missingInspections()).isEmpty();

        verify(inspections, never()).findDriverIdsWithInspectionBetween(any(), any());
    }

    // ------------------------------------------------------------ furgonetas sin devolver

    @Test
    void givenNow1959_whenSnapshot_thenNoVanIsUnreturnedYetAndNothingIsQueried() {
        assertThat(serviceAt("19:59").snapshot().unreturnedVehicles()).isEmpty();

        verify(inspections, never()).findOpenBetween(any(), any(), any());
    }

    @Test
    void givenNow2000AndAnOpenParte_whenSnapshot_thenTheVanIsListedWithItsDriver() {
        VehicleInspection open = openInspection(41L, 7L, "pedro", "1234ABC", TODAY.atTime(9, 50));
        when(inspections.findOpenBetween(DAY_START, NEXT_DAY_START, Vehicle.VehicleStatus.IN_USE))
                .thenReturn(List.of(open));

        List<AttentionService.UnreturnedVehicle> unreturned = serviceAt("20:00").snapshot().unreturnedVehicles();

        assertThat(unreturned).containsExactly(new AttentionService.UnreturnedVehicle(
                41L, 7L, "pedro", "1234ABC", TODAY.atTime(9, 50)));
    }

    // ------------------------------------------------------------ ayudas

    private AttentionService serviceAt(String time) {
        Clock clock = Clock.fixed(LocalDateTime.of(TODAY, LocalTime.parse(time)).atZone(MADRID).toInstant(), MADRID);
        return new AttentionService(shifts, inspections, clock, 15, "20:00");
    }

    /** Turno de hoy; {@code createdDaysAgo} días antes (0 = hoy a las 00:00). */
    private static ShiftAssignment shift(Long id, Long driverId, String username, String plate, String waveName,
                                         int hour, int minute, int createdDaysAgo) {
        User driver = new User();
        driver.setId(driverId);
        driver.setUsername(username);
        Vehicle vehicle = new Vehicle();
        vehicle.setLicensePlate(plate);
        Wave wave = new Wave();
        wave.setName(waveName);
        wave.setStartTime(LocalTime.of(hour, minute));

        ShiftAssignment shift = new ShiftAssignment();
        shift.setId(id);
        shift.setWorkDate(TODAY);
        shift.setWave(wave);
        shift.setDriver(driver);
        shift.setVehicle(vehicle);
        shift.setCreatedAt(TODAY.minusDays(createdDaysAgo).atStartOfDay());
        return shift;
    }

    private static VehicleInspection openInspection(Long id, Long driverId, String username, String plate,
                                                    LocalDateTime date) {
        User driver = new User();
        driver.setId(driverId);
        driver.setUsername(username);
        Vehicle vehicle = new Vehicle();
        vehicle.setLicensePlate(plate);

        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(id);
        inspection.setDriver(driver);
        inspection.setVehicle(vehicle);
        inspection.setInspectionDate(date);
        return inspection;
    }
}
