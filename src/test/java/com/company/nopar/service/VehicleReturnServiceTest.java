package com.company.nopar.service;

import com.company.nopar.dto.VehicleReturnRequest;
import com.company.nopar.entity.User;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.entity.VehicleReturn;
import com.company.nopar.exception.InvalidFileException;
import com.company.nopar.exception.InvalidKilometersException;
import com.company.nopar.exception.InvalidStateException;
import com.company.nopar.exception.ResourceNotFoundException;
import com.company.nopar.repository.VehicleInspectionRepository;
import com.company.nopar.repository.VehicleRepository;
import com.company.nopar.repository.VehicleReturnRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VehicleReturnServiceTest {

    @Mock
    private VehicleRepository vehicleRepository;

    @Mock
    private VehicleInspectionRepository inspectionRepository;

    @Mock
    private VehicleReturnRepository returnRepository;

    @Mock
    private FileStorageService fileStorageService;

    @InjectMocks
    private VehicleReturnService vehicleReturnService;

    private final User driver = user(7L, User.Role.DRIVER);
    private final User otherDriver = user(8L, User.Role.DRIVER);
    private final User admin = user(1L, User.Role.ADMIN);

    /** El contenido da igual: el almacenamiento está simulado. */
    private final MockMultipartFile photo =
            new MockMultipartFile("odometerPhoto", "vuelta.jpg", "image/jpeg", new byte[]{1, 2, 3});

    @Test
    void givenTheDriverOfTheLastReportAndNoDamages_whenReturnVehicle_thenAvailableAndReturnStored() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);
        givenPhotoStoredAs("vuelta-1.jpg");
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, true), photo, driver);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.AVAILABLE);
        assertThat(vehicle.getCurrentKilometers()).isEqualTo(15200);
        assertThat(result.getVehicle()).isSameAs(vehicle);
        assertThat(result.getReturnedBy()).isSameAs(driver);
        assertThat(result.getKilometers()).isEqualTo(15200);
        assertThat(result.getDamagesReported()).isNull();
        assertThat(result.getReturnedAt()).isNotNull();
        verify(vehicleRepository).save(vehicle);
    }

    @Test
    void givenSacksNotReturned_whenReturnVehicle_thenTheLastReportKeepsTheAnswerAndTheVanIsStillReturned() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        VehicleInspection report = givenLastReportBy(driver);
        givenPhotoStoredAs("vuelta-1.jpg");
        givenReturnSaved();

        vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, false), photo, driver);

        // las sacas son informativas: se anota la respuesta, pero la furgoneta se devuelve igual
        assertThat(report.getSacksReturned()).isFalse();
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.AVAILABLE);
    }

    @Test
    void givenSacksReturned_whenReturnVehicle_thenTheLastReportKeepsTrue() {
        givenVehicle(vehicleInUse());
        VehicleInspection report = givenLastReportBy(driver);
        givenPhotoStoredAs("vuelta-1.jpg");
        givenReturnSaved();

        vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, true), photo, driver);

        assertThat(report.getSacksReturned()).isTrue();
    }

    @Test
    void givenAValidReturn_whenReturnVehicle_thenTheLastReportIsClosedWithTimeKilometersAndPhoto() {
        givenVehicle(vehicleInUse());
        VehicleInspection report = givenLastReportBy(driver);
        givenPhotoStoredAs("vuelta-1.jpg");
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, true), photo, driver);

        assertThat(report.getReturnedAt()).isEqualTo(result.getReturnedAt()).isNotNull();
        assertThat(report.getReturnKilometers()).isEqualTo(15200);
        assertThat(report.getReturnOdometerPhotoPath()).isEqualTo("vuelta-1.jpg");
        verify(inspectionRepository).save(report);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void givenBlankDamages_whenReturnVehicle_thenTreatedAsNoDamages(String blank) {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, blank, true), photo, driver);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.AVAILABLE);
        assertThat(result.getDamagesReported()).isNull();
    }

    @Test
    void givenDamages_whenReturnVehicle_thenMaintenanceAndTrimmedDescriptionStored() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15100, "  Espejo roto  ", true), photo, driver);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.MAINTENANCE);
        assertThat(vehicle.getCurrentKilometers()).isEqualTo(15100);
        assertThat(result.getDamagesReported()).isEqualTo("Espejo roto");
    }

    @Test
    void givenAnAdminWhoDidNotMakeTheReport_whenReturnVehicle_thenAllowedAndTheReportIsClosedWithThePhoto() {
        givenVehicle(vehicleInUse());
        VehicleInspection report = givenLastReportBy(driver);
        givenPhotoStoredAs("vuelta-admin.jpg");
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, true), photo, admin);

        assertThat(result.getReturnedBy()).isSameAs(admin);
        assertThat(report.getReturnOdometerPhotoPath()).isEqualTo("vuelta-admin.jpg");
    }

    @Test
    void givenAnAdminAndAVehicleWithoutAnyReport_whenReturnVehicle_thenReturnedWithoutStoringThePhoto() {
        // un administrador puso la furgoneta en uso a mano: no hay parte donde guardar la foto
        givenVehicle(vehicleInUse());
        when(inspectionRepository.findFirstByVehicleIdOrderByInspectionDateDescIdDesc(5L))
                .thenReturn(Optional.empty());
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, true), photo, admin);

        assertThat(result.getReturnedBy()).isSameAs(admin);
        verifyNoInteractions(fileStorageService);
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenTheReportAlreadyHadAReturnPhoto_whenReturnVehicle_thenItIsReplacedAndTheOldFileDeleted() {
        givenVehicle(vehicleInUse());
        VehicleInspection report = givenLastReportBy(driver);
        report.setReturnOdometerPhotoPath("vieja.jpg");
        givenPhotoStoredAs("nueva.jpg");
        givenReturnSaved();

        vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15200, null, true), photo, driver);

        assertThat(report.getReturnOdometerPhotoPath()).isEqualTo("nueva.jpg");
        verify(fileStorageService).delete("vieja.jpg");
    }

    @Test
    void givenNoPhoto_whenReturnVehicle_thenInvalidFileAndNothingChanges() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15200, null, true), null, driver))
                .isInstanceOf(InvalidFileException.class)
                .hasMessage("La foto del cuentakilómetros es obligatoria");

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        verifyNoInteractions(fileStorageService);
        verify(vehicleRepository, never()).save(any());
        verify(returnRepository, never()).save(any());
    }

    @Test
    void givenAnEmptyPhoto_whenReturnVehicle_thenInvalidFileAndNothingChanges() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);
        MockMultipartFile empty = new MockMultipartFile("odometerPhoto", "vuelta.jpg", "image/jpeg", new byte[0]);

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15200, null, true), empty, driver))
                .isInstanceOf(InvalidFileException.class);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        verify(returnRepository, never()).save(any());
    }

    @Test
    void givenAPhotoThatIsNotAValidImage_whenReturnVehicle_thenRejectedBeforeChangingTheVehicle() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);
        when(fileStorageService.storeFile(photo)).thenThrow(new InvalidFileException("El archivo no es una imagen válida"));

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15200, null, true), photo, driver))
                .isInstanceOf(InvalidFileException.class);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        assertThat(vehicle.getCurrentKilometers()).isEqualTo(15000);
        verify(vehicleRepository, never()).save(any());
        verify(returnRepository, never()).save(any());
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenAnotherDriver_whenReturnVehicle_thenAccessDeniedAndNothingChanges() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15200, null, true), photo, otherDriver))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        verifyNoInteractions(fileStorageService);
        verify(vehicleRepository, never()).save(any());
        verify(returnRepository, never()).save(any());
    }

    @Test
    void givenAVehicleWithoutAnyReport_whenADriverReturnsIt_thenAccessDenied() {
        givenVehicle(vehicleInUse());
        when(inspectionRepository.findFirstByVehicleIdOrderByInspectionDateDescIdDesc(5L))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15200, null, true), photo, driver))
                .isInstanceOf(AccessDeniedException.class);

        verify(returnRepository, never()).save(any());
    }

    @Test
    void givenAVehicleNotInUse_whenReturnVehicle_thenInvalidState() {
        Vehicle vehicle = vehicleInUse();
        vehicle.setStatus(Vehicle.VehicleStatus.AVAILABLE);
        givenVehicle(vehicle);
        givenLastReportBy(driver);

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(15200, null, true), photo, driver))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("no está en uso");

        verify(vehicleRepository, never()).save(any());
        verify(returnRepository, never()).save(any());
    }

    @Test
    void givenAnUnknownVehicle_whenReturnVehicle_thenNotFound() {
        when(vehicleRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                99L, new VehicleReturnRequest(15200, null, true), photo, driver))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Vehículo no encontrado con ID: 99");

        verifyNoInteractions(inspectionRepository, returnRepository, fileStorageService);
    }

    @Test
    void givenKilometersBelowTheRegisteredOnes_whenReturnVehicle_thenInvalidKilometersAndNothingStored() {
        Vehicle vehicle = vehicleInUse(); // 15000 km registrados
        givenVehicle(vehicle);
        givenLastReportBy(driver);

        assertThatThrownBy(() -> vehicleReturnService.returnVehicle(
                5L, new VehicleReturnRequest(14999, null, true), photo, driver))
                .isInstanceOf(InvalidKilometersException.class)
                .hasMessageContaining("14999")
                .hasMessageContaining("15000");

        assertThat(vehicle.getCurrentKilometers()).isEqualTo(15000);
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        verifyNoInteractions(fileStorageService);
        verify(vehicleRepository, never()).save(any());
        verify(returnRepository, never()).save(any());
    }

    @Test
    void givenTheSameKilometersAsRegistered_whenReturnVehicle_thenAccepted() {
        Vehicle vehicle = vehicleInUse();
        givenVehicle(vehicle);
        givenLastReportBy(driver);
        givenReturnSaved();

        VehicleReturn result = vehicleReturnService.returnVehicle(5L, new VehicleReturnRequest(15000, null, true), photo, driver);

        assertThat(result.getKilometers()).isEqualTo(15000);
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.AVAILABLE);
    }

    private void givenVehicle(Vehicle vehicle) {
        when(vehicleRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(vehicle));
    }

    private VehicleInspection givenLastReportBy(User reportDriver) {
        VehicleInspection report = new VehicleInspection();
        report.setDriver(reportDriver);
        when(inspectionRepository.findFirstByVehicleIdOrderByInspectionDateDescIdDesc(5L))
                .thenReturn(Optional.of(report));
        return report;
    }

    private void givenPhotoStoredAs(String storedName) {
        when(fileStorageService.storeFile(photo)).thenReturn(storedName);
    }

    private void givenReturnSaved() {
        when(returnRepository.save(any(VehicleReturn.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static Vehicle vehicleInUse() {
        Vehicle vehicle = new Vehicle();
        vehicle.setId(5L);
        vehicle.setLicensePlate("1234-ABC");
        vehicle.setModel("Ford Transit");
        vehicle.setCurrentKilometers(15000);
        vehicle.setStatus(Vehicle.VehicleStatus.IN_USE);
        return vehicle;
    }

    private static User user(Long id, User.Role role) {
        User user = new User();
        user.setId(id);
        user.setUsername("user" + id);
        user.setRole(role);
        return user;
    }
}
