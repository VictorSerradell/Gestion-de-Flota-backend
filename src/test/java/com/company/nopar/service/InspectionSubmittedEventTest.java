package com.company.nopar.service;

import com.company.nopar.entity.User;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InspectionSubmittedEventTest {

    @Test
    void givenEverythingWrong_whenFrom_thenEveryIssueInTheWordsOfTheAppAndTheWeb() {
        VehicleInspection inspection = inspection(false, false, false, "Golpe en el paragolpes");

        InspectionSubmittedEvent event = InspectionSubmittedEvent.from(inspection);

        assertThat(event.inspectionId()).isEqualTo(31L);
        assertThat(event.licensePlate()).isEqualTo("1234ABC");
        assertThat(event.driverUsername()).isEqualTo("pedro");
        assertThat(event.issues())
                .containsExactly("Daños reportados", "Neumáticos mal", "Luces mal", "Sin baliza V16");
    }

    @Test
    void givenBlankDamagesAndAnAnsweredChecklist_whenFrom_thenNoIssues() {
        assertThat(InspectionSubmittedEvent.from(inspection(true, true, true, "   ")).issues()).isEmpty();
    }

    @Test
    void givenAnUnansweredCheck_whenFrom_thenItIsNotAnIssue() {
        VehicleInspection inspection = inspection(true, true, true, null);
        inspection.setTiresOk(null);

        assertThat(InspectionSubmittedEvent.from(inspection).issues()).isEmpty();
    }

    @Test
    void theIssuesAreCopiedSoLaterChangesDoNotReachTheEvent() {
        List<String> issues = new ArrayList<>(List.of("Luces mal"));
        InspectionSubmittedEvent event = new InspectionSubmittedEvent(1L, "1234ABC", "pedro", issues);

        issues.add("Neumáticos mal");

        assertThat(event.issues()).containsExactly("Luces mal");
        assertThatThrownBy(() -> event.issues().add("otro")).isInstanceOf(UnsupportedOperationException.class);
    }

    private static VehicleInspection inspection(boolean tiresOk, boolean lightsOk, boolean beacon, String damages) {
        Vehicle vehicle = new Vehicle();
        vehicle.setLicensePlate("1234ABC");
        User driver = new User();
        driver.setUsername("pedro");
        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(31L);
        inspection.setVehicle(vehicle);
        inspection.setDriver(driver);
        inspection.setTiresOk(tiresOk);
        inspection.setLightsOk(lightsOk);
        inspection.setBeaconV16Present(beacon);
        inspection.setDamagesReported(damages);
        return inspection;
    }
}
