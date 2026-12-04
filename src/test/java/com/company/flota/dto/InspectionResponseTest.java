package com.company.flota.dto;

import com.company.flota.entity.FuelLevel;
import com.company.flota.entity.User;
import com.company.flota.entity.Vehicle;
import com.company.flota.entity.VehicleInspection;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InspectionResponseTest {

    @Test
    void givenInspection_whenFrom_thenCopiesOnlyPublicData() {
        VehicleInspection inspection = fullInspection();

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.vehicleId()).isEqualTo(5L);
        assertThat(response.vehicleLicensePlate()).isEqualTo("1234-ABC");
        assertThat(response.driverId()).isEqualTo(7L);
        assertThat(response.driverUsername()).isEqualTo("conductor1");
        assertThat(response.kilometers()).isEqualTo(15000);
        assertThat(response.tiresOk()).isTrue();
        assertThat(response.status()).isEqualTo(VehicleInspection.InspectionStatus.APPROVED);
        assertThat(response.odometerPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/odometer");
        assertThat(response.beaconPhotoUrl()).isNull();
        assertThat(response.exteriorPhotoUrl()).isNull();
        assertThat(response.frontPhotoUrl()).isNull();
        // ni el hash de la contraseña ni la ruta de las fotos en el servidor salen en la respuesta
        assertThat(response.toString())
                .doesNotContain("hash-que-no-debe-salir")
                .doesNotContain("/srv/uploads");
    }

    @Test
    void givenInspectionWithoutVehicleNorDriver_whenFrom_thenDoesNotFail() {
        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(1L);
        inspection.setStatus(VehicleInspection.InspectionStatus.SUBMITTED);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.vehicleId()).isNull();
        assertThat(response.driverId()).isNull();
        assertThat(response.driverUsername()).isNull();
        assertThat(response.status()).isEqualTo(VehicleInspection.InspectionStatus.SUBMITTED);
    }

    @Test
    void givenSeveralInspections_whenFromAll_thenMapsEachOne() {
        List<InspectionResponse> responses = InspectionResponse.fromAll(List.of(fullInspection(), new VehicleInspection()));

        assertThat(responses).hasSize(2);
        assertThat(responses.get(0).driverUsername()).isEqualTo("conductor1");
    }

    @Test
    void givenReviewedInspection_whenFrom_thenIncludesReviewerUsernameAndDate() {
        VehicleInspection inspection = fullInspection();
        User admin = new User();
        admin.setId(1L);
        admin.setUsername("admin");
        admin.setPassword("$2a$10$otro-hash-que-no-debe-salir");
        admin.setRole(User.Role.ADMIN);
        LocalDateTime reviewedAt = LocalDateTime.of(2026, 11, 18, 9, 30);
        inspection.setReviewedBy(admin);
        inspection.setReviewedAt(reviewedAt);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.reviewedByUsername()).isEqualTo("admin");
        assertThat(response.reviewedAt()).isEqualTo(reviewedAt);
        assertThat(response.toString()).doesNotContain("otro-hash-que-no-debe-salir");
    }

    @Test
    void givenInspectionWithPhotos_whenFrom_thenExposesOnlyTheApiUrlsNeverTheStoredNames() {
        VehicleInspection inspection = fullInspection();
        inspection.setOdometerPhotoPath("3f2c9a-odometro.jpg");
        inspection.setBeaconPhotoPath("7b1d44-baliza.png");
        inspection.setExteriorPhotosPath("c9e0aa-exterior.jpg");
        inspection.setExteriorFrontPhotoPath("11aa-frontal.jpg");
        inspection.setExteriorLeftPhotoPath("22bb-izquierda.jpg");
        inspection.setExteriorRightPhotoPath("33cc-derecha.jpg");
        inspection.setExteriorRearPhotoPath("44dd-trasera.jpg");
        inspection.setReturnOdometerPhotoPath("55ee-vuelta.jpg");

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.odometerPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/odometer");
        assertThat(response.beaconPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/beacon");
        assertThat(response.exteriorPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/exterior");
        assertThat(response.frontPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/front");
        assertThat(response.leftPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/left");
        assertThat(response.rightPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/right");
        assertThat(response.rearPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/rear");
        assertThat(response.returnOdometerPhotoUrl()).isEqualTo("/api/v1/inspections/1/photos/return-odometer");
        assertThat(response.toString())
                .doesNotContain("odometro.jpg")
                .doesNotContain("baliza.png")
                .doesNotContain("exterior.jpg")
                .doesNotContain("frontal.jpg")
                .doesNotContain("izquierda.jpg")
                .doesNotContain("derecha.jpg")
                .doesNotContain("trasera.jpg")
                .doesNotContain("vuelta.jpg");
    }

    @Test
    void givenInspectionWithoutPhotosOrId_whenFrom_thenNoPhotoUrls() {
        InspectionResponse response = InspectionResponse.from(new VehicleInspection());

        assertThat(response.odometerPhotoUrl()).isNull();
        assertThat(response.beaconPhotoUrl()).isNull();
        assertThat(response.exteriorPhotoUrl()).isNull();
        assertThat(response.frontPhotoUrl()).isNull();
        assertThat(response.leftPhotoUrl()).isNull();
        assertThat(response.rightPhotoUrl()).isNull();
        assertThat(response.rearPhotoUrl()).isNull();
        assertThat(response.returnOdometerPhotoUrl()).isNull();
    }

    @Test
    void givenInspectionClosedByTheReturnToBase_whenFrom_thenExposesTheReturnTimeAndKilometers() {
        VehicleInspection inspection = fullInspection();
        inspection.setReturnedAt(LocalDateTime.of(2026, 11, 28, 18, 45));
        inspection.setReturnKilometers(15210);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.returnedAt()).isEqualTo(LocalDateTime.of(2026, 11, 28, 18, 45));
        assertThat(response.returnKilometers()).isEqualTo(15210);
    }

    @Test
    void givenInspectionNotReturnedYet_whenFrom_thenNoReturnData() {
        InspectionResponse response = InspectionResponse.from(fullInspection());

        assertThat(response.returnedAt()).isNull();
        assertThat(response.returnKilometers()).isNull();
        assertThat(response.returnOdometerPhotoUrl()).isNull();
    }

    @Test
    void givenInspectionLinkedToAShift_whenFrom_thenExposesTheShiftAndWhetherTheVanMatches() {
        VehicleInspection inspection = fullInspection();
        inspection.setShiftId(40L);
        inspection.setMatchesAssignedVehicle(false);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.shiftId()).isEqualTo(40L);
        assertThat(response.assignedVehicleMatches()).isFalse();
    }

    @Test
    void givenInspectionWithoutShift_whenFrom_thenNoLinkAndTheLeftoverFlagIsHidden() {
        // al borrar un turno la base de datos pone shift_id a null pero deja la marca: sin turno no se muestra
        VehicleInspection inspection = fullInspection();
        inspection.setShiftId(null);
        inspection.setMatchesAssignedVehicle(true);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.shiftId()).isNull();
        assertThat(response.assignedVehicleMatches()).isNull();
    }

    // ------------------------------------------------------------ combustible, sacas y parte anterior

    @Test
    void givenFuelAndSacks_whenFrom_thenCopiesThem() {
        VehicleInspection inspection = fullInspection();
        inspection.setFuelLevel(FuelLevel.THREE_QUARTERS);
        inspection.setSacksInside(true);
        inspection.setSacksReturned(false);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.fuelLevel()).isEqualTo(FuelLevel.THREE_QUARTERS);
        assertThat(response.sacksInside()).isTrue();
        assertThat(response.sacksReturned()).isFalse();
    }

    @Test
    void givenSacksInsideAndAPreviousInspection_whenFrom_thenNeverCarriesPreviousUse() {
        // from(...) es la vista del conductor: nunca ve quién tuvo antes la furgoneta
        VehicleInspection inspection = fullInspection();
        inspection.setSacksInside(true);
        inspection.setPreviousInspectionId(40L);

        InspectionResponse response = InspectionResponse.from(inspection);

        assertThat(response.previousUse()).isNull();
        assertThat(response.toString()).doesNotContain("pedro");
    }

    @Test
    void givenThePreviousInspection_whenForStaff_thenBuildsPreviousUseFromIt() {
        LocalDateTime returnedAt = LocalDateTime.of(2026, 11, 30, 19, 40);
        VehicleInspection previous = inspectionBy(40L, "pedro");
        previous.setReturnedAt(returnedAt);
        previous.setSacksReturned(true);
        VehicleInspection inspection = fullInspection();
        inspection.setSacksInside(true);
        inspection.setPreviousInspectionId(40L);

        InspectionResponse response = InspectionResponse.forStaff(inspection, Map.of(40L, previous));

        assertThat(response.previousUse()).isEqualTo(new InspectionResponse.PreviousUse("pedro", returnedAt, true));
        assertThat(response.driverUsername()).isEqualTo("conductor1");
    }

    @Test
    void givenNoPreviousIdOrNotInTheMap_whenForStaff_thenNoPreviousUseAndDoesNotThrow() {
        VehicleInspection withoutId = fullInspection();
        VehicleInspection missing = fullInspection();
        missing.setPreviousInspectionId(40L);

        assertThat(InspectionResponse.forStaff(withoutId, Map.of()).previousUse()).isNull();
        assertThat(InspectionResponse.forStaff(missing, Map.of()).previousUse()).isNull();
    }

    @Test
    void givenAPreviousInspectionNeverReturned_whenForStaff_thenPreviousUseHasNoReturnData() {
        VehicleInspection previous = inspectionBy(40L, "pedro");
        VehicleInspection inspection = fullInspection();
        inspection.setPreviousInspectionId(40L);

        InspectionResponse response = InspectionResponse.forStaff(inspection, Map.of(40L, previous));

        assertThat(response.previousUse()).isEqualTo(new InspectionResponse.PreviousUse("pedro", null, null));
    }

    @Test
    void response_doesNotDeclareEntitiesNorSensitiveComponents() {
        List<String> components = Arrays.stream(InspectionResponse.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();

        assertThat(components).doesNotContain(
                "driver", "vehicle", "reviewedBy", "password",
                "odometerPhotoPath", "beaconPhotoPath", "exteriorPhotosPath",
                "exteriorFrontPhotoPath", "exteriorLeftPhotoPath", "exteriorRightPhotoPath", "exteriorRearPhotoPath",
                "returnOdometerPhotoPath", "previousInspectionId");
    }

    /** Un parte (el anterior de la misma furgoneta) hecho por el conductor indicado. */
    private static VehicleInspection inspectionBy(Long id, String username) {
        User author = new User();
        author.setId(99L);
        author.setUsername(username);
        author.setPassword("$2a$10$hash-que-no-debe-salir");
        author.setRole(User.Role.DRIVER);

        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(id);
        inspection.setDriver(author);
        inspection.setStatus(VehicleInspection.InspectionStatus.APPROVED);
        return inspection;
    }

    private static VehicleInspection fullInspection() {
        Vehicle vehicle = new Vehicle();
        vehicle.setId(5L);
        vehicle.setLicensePlate("1234-ABC");

        User driver = new User();
        driver.setId(7L);
        driver.setUsername("conductor1");
        driver.setPassword("$2a$10$hash-que-no-debe-salir");
        driver.setRole(User.Role.DRIVER);

        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(1L);
        inspection.setVehicle(vehicle);
        inspection.setDriver(driver);
        inspection.setKilometers(15000);
        inspection.setTiresOk(true);
        inspection.setLightsOk(true);
        inspection.setBeaconV16Present(true);
        inspection.setOdometerPhotoPath("/srv/uploads/odometro.jpg");
        inspection.setStatus(VehicleInspection.InspectionStatus.APPROVED);
        return inspection;
    }
}
