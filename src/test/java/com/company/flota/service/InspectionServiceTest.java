package com.company.flota.service;

import com.company.flota.dto.InspectionCreateRequest;
import com.company.flota.dto.InspectionReviewRequest.Decision;
import com.company.flota.entity.FuelLevel;
import com.company.flota.entity.InspectionPhotoType;
import com.company.flota.entity.ShiftAssignment;
import com.company.flota.entity.User;
import com.company.flota.entity.Vehicle;
import com.company.flota.entity.VehicleInspection;
import com.company.flota.entity.VehicleInspection.InspectionStatus;
import com.company.flota.exception.InvalidFileException;
import com.company.flota.exception.InvalidKilometersException;
import com.company.flota.exception.InvalidStateException;
import com.company.flota.exception.ResourceNotFoundException;
import com.company.flota.repository.ShiftAssignmentRepository;
import com.company.flota.repository.VehicleInspectionRepository;
import com.company.flota.repository.VehicleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InspectionServiceTest {

    @Mock
    private VehicleInspectionRepository inspectionRepository;

    @Mock
    private VehicleRepository vehicleRepository;

    @Mock
    private ShiftAssignmentRepository shiftRepository;

    @Mock
    private FileStorageService fileStorageService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private InspectionService inspectionService;

    private final MockMultipartFile odometer = photo("odometerPhoto");
    private final MockMultipartFile beacon = photo("beaconPhoto");
    private final ExteriorPhotos exterior = new ExteriorPhotos(
            photo("frontPhoto"), photo("leftPhoto"), photo("rightPhoto"), photo("rearPhoto"));
    private final User driver = new User();

    @BeforeEach
    void startTransactionSynchronization() {
        // el servicio es @Transactional: aqui simulamos el ciclo de vida de la transaccion a mano
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.initSynchronization();
        }
    }

    @AfterEach
    void clearTransactionSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    // ------------------------------------------------------------ alta del parte

    @Test
    void givenCleanChecklistAndNoDamages_whenCreateInspection_thenApprovedAndChecklistStored() {
        Vehicle vehicle = vehicle();
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        // daños en blanco: cuenta como "sin daños"
        VehicleInspection result = inspectionService.createInspection(
                request(5L, true, true, true, "   "), odometer, null, exterior, driver);

        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
        assertThat(result.getTiresOk()).isTrue();
        assertThat(result.getLightsOk()).isTrue();
        assertThat(result.getBeaconV16Present()).isTrue();
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        assertThat(vehicle.getCurrentKilometers()).isEqualTo(20000);
        // un parte aprobado solo no avisa a nadie
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void givenDamagesReported_whenCreateInspection_thenSubmittedForReview() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        VehicleInspection result = inspectionService.createInspection(
                request(5L, true, true, true, "Rayón en la puerta"), odometer, null, exterior, driver);

        assertThat(result.getStatus()).isEqualTo(InspectionStatus.SUBMITTED);
        assertThat(result.getDamagesReported()).isEqualTo("Rayón en la puerta");
    }

    @Test
    void givenDamagesAndFailedChecks_whenCreateInspection_thenOneEventWithTheIssuesIsPublished() {
        driver.setUsername("pedro");
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> {
            VehicleInspection saved = call.getArgument(0);
            saved.setId(31L);
            return saved;
        });

        inspectionService.createInspection(
                request(5L, false, true, false, "Rayón en la puerta"), odometer, null, exterior, driver);

        ArgumentCaptor<InspectionSubmittedEvent> event = ArgumentCaptor.forClass(InspectionSubmittedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().inspectionId()).isEqualTo(31L);
        assertThat(event.getValue().licensePlate()).isEqualTo("1234-ABC");
        assertThat(event.getValue().driverUsername()).isEqualTo("pedro");
        assertThat(event.getValue().issues())
                .containsExactly("Daños reportados", "Neumáticos mal", "Sin baliza V16");
    }

    @Test
    void givenAFailedLightCheck_whenCreateInspection_thenTheEventNamesOnlyThatIssue() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        inspectionService.createInspection(
                request(5L, true, false, true, "  "), odometer, null, exterior, driver);

        ArgumentCaptor<InspectionSubmittedEvent> event = ArgumentCaptor.forClass(InspectionSubmittedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().issues()).containsExactly("Luces mal");
    }

    @Test
    void givenADamagedVehicle_whenCreateInspectionWithDamages_thenItStillKeepsItsStatusAndAdminsAreWarned() {
        Vehicle vehicle = vehicle();
        vehicle.setStatus(Vehicle.VehicleStatus.DAMAGED);
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        inspectionService.createInspection(request(5L), odometer, null, exterior, driver);

        // el parte con daños solo avisa: el estado de la furgoneta lo cambia el administrador al rechazarlo
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.DAMAGED);
        verify(eventPublisher).publishEvent(any(InspectionSubmittedEvent.class));
    }

    @Test
    void givenMissingExteriorPhotos_whenCreateInspectionWithDamages_thenNothingIsPublished() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));

        assertThatThrownBy(() -> inspectionService.createInspection(
                request(5L, true, true, true, "Rayón"), odometer, null, null, driver))
                .isInstanceOf(InvalidFileException.class);

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void givenAFailedCheck_whenCreateInspection_thenSubmittedForReview() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        VehicleInspection result = inspectionService.createInspection(
                request(5L, true, false, true, null), odometer, null, exterior, driver);

        assertThat(result.getStatus()).isEqualTo(InspectionStatus.SUBMITTED);
        assertThat(result.getLightsOk()).isFalse();
    }

    @Test
    void givenValidRequest_whenCreateInspection_thenStoresPhotosAndKeepsFilesOnCommit() {
        Vehicle vehicle = vehicle();
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(fileStorageService.storeFile(beacon)).thenReturn("beacon.jpg");
        when(fileStorageService.storeFile(exterior.front())).thenReturn("front.jpg");
        when(fileStorageService.storeFile(exterior.left())).thenReturn("left.jpg");
        when(fileStorageService.storeFile(exterior.right())).thenReturn("right.jpg");
        when(fileStorageService.storeFile(exterior.rear())).thenReturn("rear.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        VehicleInspection result = inspectionService.createInspection(request(5L), odometer, beacon, exterior, driver);

        assertThat(result.getOdometerPhotoPath()).isEqualTo("odo.jpg");
        assertThat(result.getBeaconPhotoPath()).isEqualTo("beacon.jpg");
        assertThat(result.getExteriorFrontPhotoPath()).isEqualTo("front.jpg");
        assertThat(result.getExteriorLeftPhotoPath()).isEqualTo("left.jpg");
        assertThat(result.getExteriorRightPhotoPath()).isEqualTo("right.jpg");
        assertThat(result.getExteriorRearPhotoPath()).isEqualTo("rear.jpg");
        assertThat(result.getExteriorPhotosPath()).isNull(); // la foto exterior única es de los partes antiguos
        assertThat(result.getDriver()).isSameAs(driver);
        assertThat(result.getKilometers()).isEqualTo(20000);
        verify(vehicleRepository).save(vehicle);

        finishTransaction(TransactionSynchronization.STATUS_COMMITTED);
        verify(fileStorageService, never()).delete(any());
    }

    // ------------------------------------------------------------ enlace informativo con el turno del día

    @Test
    void givenDriverWithShiftOfTheDayAndTheAssignedVan_whenCreateInspection_thenLinkedAndMatching() {
        driver.setId(7L);
        stubPersistableInspection();
        when(shiftRepository.findByWorkDateAndDriverId(LocalDate.now(), 7L))
                .thenReturn(Optional.of(shiftWithVan(40L, 5L)));

        VehicleInspection result = inspectionService.createInspection(
                request(5L, true, true, true, null), odometer, null, exterior, driver);

        assertThat(result.getShiftId()).isEqualTo(40L);
        assertThat(result.getMatchesAssignedVehicle()).isTrue();
        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
    }

    @Test
    void givenDriverWithShiftOfTheDayAndAnotherVan_whenCreateInspection_thenLinkedNotMatchingAndNeverRejected() {
        driver.setId(7L);
        stubPersistableInspection();
        when(shiftRepository.findByWorkDateAndDriverId(LocalDate.now(), 7L))
                .thenReturn(Optional.of(shiftWithVan(40L, 9L)));

        VehicleInspection result = inspectionService.createInspection(
                request(5L, true, true, true, null), odometer, null, exterior, driver);

        // el parte se acepta con normalidad: la discrepancia solo queda anotada para quien lo revise
        assertThat(result.getShiftId()).isEqualTo(40L);
        assertThat(result.getMatchesAssignedVehicle()).isFalse();
        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
        verify(inspectionRepository).save(result);
    }

    @Test
    void givenDriverWithoutShiftOfTheDay_whenCreateInspection_thenNoLinkAndNeverRejected() {
        driver.setId(7L);
        stubPersistableInspection();
        when(shiftRepository.findByWorkDateAndDriverId(LocalDate.now(), 7L)).thenReturn(Optional.empty());

        VehicleInspection result = inspectionService.createInspection(
                request(5L, true, true, true, null), odometer, null, exterior, driver);

        assertThat(result.getShiftId()).isNull();
        assertThat(result.getMatchesAssignedVehicle()).isNull();
        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
    }

    // ------------------------------------------------------------ combustible y sacas

    @Test
    void givenFuelAndSacksOnly_whenCreateInspection_thenApprovedAndNoEvent() {
        stubPersistableInspection();

        VehicleInspection result = inspectionService.createInspection(
                requestWith(FuelLevel.RESERVE, false), odometer, null, exterior, driver);

        // el combustible y las sacas son informativos: ni dejan el parte en revisión ni avisan a nadie
        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
        assertThat(result.getFuelLevel()).isEqualTo(FuelLevel.RESERVE);
        assertThat(result.getSacksInside()).isFalse();
        assertThat(result.getSacksReturned()).isNull();
        assertThat(result.getPreviousInspectionId()).isNull();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void givenSacksInside_whenCreateInspection_thenKeepsThePreviousInspectionIdAndStaysApproved() {
        stubPersistableInspection();
        when(inspectionRepository.findFirstByVehicleIdOrderByInspectionDateDescIdDesc(5L))
                .thenReturn(Optional.of(inspection(40L, InspectionStatus.APPROVED)));

        VehicleInspection result = inspectionService.createInspection(
                requestWith(FuelLevel.FULL, true), odometer, null, exterior, driver);

        assertThat(result.getSacksInside()).isTrue();
        assertThat(result.getPreviousInspectionId()).isEqualTo(40L);
        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void givenSacksInsideAndNoPreviousInspection_whenCreateInspection_thenPreviousIdIsNull() {
        stubPersistableInspection();
        when(inspectionRepository.findFirstByVehicleIdOrderByInspectionDateDescIdDesc(5L))
                .thenReturn(Optional.empty());

        VehicleInspection result = inspectionService.createInspection(
                requestWith(FuelLevel.QUARTER, true), odometer, null, exterior, driver);

        assertThat(result.getSacksInside()).isTrue();
        assertThat(result.getPreviousInspectionId()).isNull();
    }

    @Test
    void givenNoSacksInside_whenCreateInspection_thenDoesNotLookForThePreviousInspection() {
        stubPersistableInspection();

        inspectionService.createInspection(
                requestWith(FuelLevel.HALF, false), odometer, null, exterior, driver);

        verify(inspectionRepository, never()).findFirstByVehicleIdOrderByInspectionDateDescIdDesc(any());
    }

    // ------------------------------------------------------------ parte anterior (solo para el personal)

    @Test
    void givenInspectionsWithAndWithoutPrevious_whenPreviousInspectionsOf_thenLoadsOnlyTheReferencedOnesInOneQuery() {
        VehicleInspection withPrevious = inspection(41L, InspectionStatus.APPROVED);
        withPrevious.setPreviousInspectionId(40L);
        VehicleInspection without = inspection(42L, InspectionStatus.APPROVED);
        VehicleInspection previous = inspection(40L, InspectionStatus.APPROVED);
        when(inspectionRepository.findWithDetailsByIdIn(Set.of(40L))).thenReturn(List.of(previous));

        Map<Long, VehicleInspection> result = inspectionService.previousInspectionsOf(List.of(withPrevious, without));

        assertThat(result).containsOnlyKeys(40L);
        assertThat(result.get(40L)).isSameAs(previous);
    }

    @Test
    void givenNoReferencedPrevious_whenPreviousInspectionsOf_thenEmptyAndNoQuery() {
        Map<Long, VehicleInspection> result =
                inspectionService.previousInspectionsOf(List.of(inspection(42L, InspectionStatus.APPROVED)));

        assertThat(result).isEmpty();
        verify(inspectionRepository, never()).findWithDetailsByIdIn(any());
    }

    @Test
    void givenKilometersBelowTheRegisteredOnes_whenCreateInspection_thenInvalidKilometersAndNothingStored() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle())); // 15000 km registrados
        InspectionCreateRequest rollback =
                new InspectionCreateRequest(
                        5L, 14999, true, true, true, null, true, true, true, FuelLevel.HALF, false);

        assertThatThrownBy(() -> inspectionService.createInspection(rollback, odometer, null, exterior, driver))
                .isInstanceOf(InvalidKilometersException.class)
                .hasMessageContaining("14999")
                .hasMessageContaining("15000");

        verifyNoInteractions(fileStorageService);
        verify(vehicleRepository, never()).save(any());
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenSameKilometersAsRegistered_whenCreateInspection_thenAccepted() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));
        InspectionCreateRequest sameKilometers =
                new InspectionCreateRequest(
                        5L, 15000, true, true, true, null, true, true, true, FuelLevel.HALF, false);

        VehicleInspection result = inspectionService.createInspection(sameKilometers, odometer, null, exterior, driver);

        assertThat(result.getKilometers()).isEqualTo(15000);
    }

    @Test
    void givenDamagedVehicle_whenCreateInspection_thenKeepsItsStatusButUpdatesKilometers() {
        Vehicle vehicle = vehicle();
        vehicle.setStatus(Vehicle.VehicleStatus.DAMAGED);
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        inspectionService.createInspection(request(5L), odometer, null, exterior, driver);

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.DAMAGED);
        assertThat(vehicle.getCurrentKilometers()).isEqualTo(20000);
        verify(vehicleRepository).save(vehicle);
    }

    @Test
    void givenVehicleInMaintenance_whenCreateInspection_thenInvalidStateAndNothingStoredNorChanged() {
        Vehicle vehicle = vehicle();
        vehicle.setStatus(Vehicle.VehicleStatus.MAINTENANCE);
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle));

        assertThatThrownBy(() -> inspectionService.createInspection(request(5L), odometer, beacon, exterior, driver))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("mantenimiento");

        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.MAINTENANCE);
        assertThat(vehicle.getCurrentKilometers()).isEqualTo(15000);
        verifyNoInteractions(fileStorageService);
        verify(vehicleRepository, never()).save(any());
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenUnknownVehicle_whenCreateInspection_thenNotFoundAndNothingStored() {
        when(vehicleRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inspectionService.createInspection(request(99L), odometer, beacon, exterior, driver))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Vehículo no encontrado con ID: 99");

        verifyNoInteractions(fileStorageService);
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenEmptyOdometerPhoto_whenCreateInspection_thenInvalidFileAndNothingStored() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        MockMultipartFile emptyOdometer = new MockMultipartFile("odometerPhoto", "odo.jpg", "image/jpeg", new byte[0]);

        assertThatThrownBy(() -> inspectionService.createInspection(request(5L), emptyOdometer, beacon, exterior, driver))
                .isInstanceOf(InvalidFileException.class)
                .hasMessageContaining("cuentakilómetros");

        verifyNoInteractions(fileStorageService);
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenNoExteriorPhotos_whenCreateInspection_thenInvalidFileAndNothingStored() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));

        assertThatThrownBy(() -> inspectionService.createInspection(request(5L), odometer, beacon, null, driver))
                .isInstanceOf(InvalidFileException.class)
                .hasMessageContaining("frontal");

        verifyNoInteractions(fileStorageService);
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenAnyOfTheFourExteriorPhotosMissingOrEmpty_whenCreateInspection_thenInvalidFileNamingItAndNothingStored() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        MockMultipartFile empty = new MockMultipartFile("photo", "x.jpg", "image/jpeg", new byte[0]);
        MockMultipartFile ok = photo("ok");

        // (qué foto falta, o viene vacía, y qué dice el error): las cuatro son obligatorias
        record Case(ExteriorPhotos photos, String named) { }
        List<Case> cases = List.of(
                new Case(new ExteriorPhotos(null, ok, ok, ok), "frontal"),
                new Case(new ExteriorPhotos(empty, ok, ok, ok), "frontal"),
                new Case(new ExteriorPhotos(ok, null, ok, ok), "lateral izquierdo"),
                new Case(new ExteriorPhotos(ok, empty, ok, ok), "lateral izquierdo"),
                new Case(new ExteriorPhotos(ok, ok, null, ok), "lateral derecho"),
                new Case(new ExteriorPhotos(ok, ok, empty, ok), "lateral derecho"),
                new Case(new ExteriorPhotos(ok, ok, ok, null), "trasera"),
                new Case(new ExteriorPhotos(ok, ok, ok, empty), "trasera"));

        for (Case missing : cases) {
            assertThatThrownBy(() -> inspectionService.createInspection(request(5L), odometer, beacon, missing.photos(), driver))
                    .as(missing.named())
                    .isInstanceOf(InvalidFileException.class)
                    .hasMessageContaining(missing.named());
        }

        verifyNoInteractions(fileStorageService);
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenSecondPhotoIsRejected_whenCreateInspection_thenFirstPhotoIsDeletedOnRollback() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(fileStorageService.storeFile(beacon)).thenThrow(new InvalidFileException("Formato de archivo no permitido"));

        assertThatThrownBy(() -> inspectionService.createInspection(request(5L), odometer, beacon, exterior, driver))
                .isInstanceOf(InvalidFileException.class);

        finishTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(fileStorageService).delete("odo.jpg");
        verify(inspectionRepository, never()).save(any());
    }

    @Test
    void givenASidePhotoIsRejected_whenCreateInspection_thenThePhotosAlreadyStoredAreDeletedOnRollback() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(fileStorageService.storeFile(beacon)).thenReturn("beacon.jpg");
        when(fileStorageService.storeFile(exterior.front())).thenReturn("front.jpg");
        when(fileStorageService.storeFile(exterior.left())).thenThrow(new InvalidFileException("Formato de archivo no permitido"));

        assertThatThrownBy(() -> inspectionService.createInspection(request(5L), odometer, beacon, exterior, driver))
                .isInstanceOf(InvalidFileException.class);

        finishTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(fileStorageService).delete("odo.jpg");
        verify(fileStorageService).delete("beacon.jpg");
        verify(fileStorageService).delete("front.jpg");
        verify(inspectionRepository, never()).save(any());
    }

    // ------------------------------------------------------------ revisión por un administrador

    @Test
    void givenSubmittedInspection_whenApprove_thenApprovedWithReviewerAndDate() {
        VehicleInspection inspection = inspection(1L, InspectionStatus.SUBMITTED);
        Vehicle vehicle = vehicle();
        vehicle.setStatus(Vehicle.VehicleStatus.IN_USE);
        inspection.setVehicle(vehicle);
        User admin = new User();
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspection));
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));
        LocalDateTime before = LocalDateTime.now().minusSeconds(1);

        VehicleInspection result = inspectionService.reviewInspection(1L, Decision.APPROVED, admin);

        assertThat(result.getStatus()).isEqualTo(InspectionStatus.APPROVED);
        assertThat(result.getReviewedBy()).isSameAs(admin);
        assertThat(result.getReviewedAt()).isAfter(before);
        // aprobar no toca el vehículo
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.IN_USE);
        verify(vehicleRepository, never()).save(any());
    }

    @Test
    void givenSubmittedInspection_whenReject_thenRejectedAndVehicleGoesToMaintenance() {
        VehicleInspection inspection = inspection(1L, InspectionStatus.SUBMITTED);
        Vehicle vehicle = vehicle();
        vehicle.setStatus(Vehicle.VehicleStatus.IN_USE);
        inspection.setVehicle(vehicle);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspection));
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));

        VehicleInspection result = inspectionService.reviewInspection(1L, Decision.REJECTED, new User());

        assertThat(result.getStatus()).isEqualTo(InspectionStatus.REJECTED);
        assertThat(vehicle.getStatus()).isEqualTo(Vehicle.VehicleStatus.MAINTENANCE);
        verify(vehicleRepository).save(vehicle);
    }

    @Test
    void givenAlreadyReviewedInspection_whenReview_thenInvalidStateAndNothingSaved() {
        VehicleInspection inspection = inspection(1L, InspectionStatus.APPROVED);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspection));

        assertThatThrownBy(() -> inspectionService.reviewInspection(1L, Decision.REJECTED, new User()))
                .isInstanceOf(InvalidStateException.class)
                .hasMessageContaining("ya fue revisada");

        assertThat(inspection.getStatus()).isEqualTo(InspectionStatus.APPROVED);
        verify(inspectionRepository, never()).save(any());
        verifyNoInteractions(vehicleRepository);
    }

    @Test
    void givenUnknownInspection_whenReview_thenNotFound() {
        when(inspectionRepository.findWithDetailsById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inspectionService.reviewInspection(99L, Decision.APPROVED, new User()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Inspección no encontrada con ID: 99");
    }

    // ------------------------------------------------------------ lecturas paginadas

    @Test
    void givenPageAndSize_whenGetAllInspections_thenNewestFirstOrderIsFixedByTheServer() {
        Page<VehicleInspection> page = new PageImpl<>(List.of(inspection(1L, InspectionStatus.SUBMITTED)));
        when(inspectionRepository.findAll(PageRequest.of(2, 10, newestFirst()))).thenReturn(page);

        assertThat(inspectionService.getAllInspections(2, 10)).isSameAs(page);
    }

    @Test
    void givenVehicle_whenGetInspectionsByVehicle_thenQueriesThatVehicleNewestFirst() {
        Page<VehicleInspection> page = new PageImpl<>(List.of());
        when(inspectionRepository.findByVehicleId(5L, PageRequest.of(0, 20, newestFirst()))).thenReturn(page);

        assertThat(inspectionService.getInspectionsByVehicle(5L, 0, 20)).isSameAs(page);
    }

    @Test
    void givenDriver_whenGetInspectionsByDriver_thenQueriesThatDriverNewestFirst() {
        Page<VehicleInspection> page = new PageImpl<>(List.of());
        when(inspectionRepository.findByDriverId(7L, PageRequest.of(1, 5, newestFirst()))).thenReturn(page);

        assertThat(inspectionService.getInspectionsByDriver(7L, 1, 5)).isSameAs(page);
    }

    @Test
    void givenStatus_whenGetInspectionsByStatus_thenQueriesThatStatusNewestFirst() {
        Page<VehicleInspection> page = new PageImpl<>(List.of());
        when(inspectionRepository.findByStatus(InspectionStatus.SUBMITTED, PageRequest.of(0, 50, newestFirst())))
                .thenReturn(page);

        assertThat(inspectionService.getInspectionsByStatus(InspectionStatus.SUBMITTED, 0, 50)).isSameAs(page);
    }

    // ------------------------------------------------------------ fotos del parte

    @Test
    void givenTheAuthor_whenGetPhoto_thenLoadsTheStoredFile() {
        User author = userWithRole(7L, User.Role.DRIVER);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspectionWithOdometer(1L, author)));
        FileStorageService.StoredFile stored = storedJpeg();
        when(fileStorageService.load("odo.jpg")).thenReturn(stored);

        assertThat(inspectionService.getPhoto(1L, InspectionPhotoType.ODOMETER, author)).isSameAs(stored);
    }

    @Test
    void givenAnAdmin_whenGetPhotoOfAnotherDriver_thenLoadsTheStoredFile() {
        User author = userWithRole(7L, User.Role.DRIVER);
        User admin = userWithRole(1L, User.Role.ADMIN);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspectionWithOdometer(1L, author)));
        FileStorageService.StoredFile stored = storedJpeg();
        when(fileStorageService.load("odo.jpg")).thenReturn(stored);

        assertThat(inspectionService.getPhoto(1L, InspectionPhotoType.ODOMETER, admin)).isSameAs(stored);
    }

    @Test
    void givenAManager_whenGetPhotoOfADriver_thenLoadsTheStoredFile() {
        User author = userWithRole(7L, User.Role.DRIVER);
        User manager = userWithRole(5L, User.Role.MANAGER);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspectionWithOdometer(1L, author)));
        FileStorageService.StoredFile stored = storedJpeg();
        when(fileStorageService.load("odo.jpg")).thenReturn(stored);

        assertThat(inspectionService.getPhoto(1L, InspectionPhotoType.ODOMETER, manager)).isSameAs(stored);
    }

    @Test
    void givenAnotherDriver_whenGetPhoto_thenAccessDeniedAndTheFileIsNotRead() {
        User author = userWithRole(7L, User.Role.DRIVER);
        User other = userWithRole(8L, User.Role.DRIVER);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspectionWithOdometer(1L, author)));

        assertThatThrownBy(() -> inspectionService.getPhoto(1L, InspectionPhotoType.ODOMETER, other))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(fileStorageService);
    }

    @Test
    void givenUnknownInspection_whenGetPhoto_thenNotFound() {
        when(inspectionRepository.findWithDetailsById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> inspectionService.getPhoto(99L, InspectionPhotoType.ODOMETER, userWithRole(1L, User.Role.ADMIN)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");

        verifyNoInteractions(fileStorageService);
    }

    @Test
    void givenInspectionWithoutThatPhoto_whenGetPhoto_thenNotFound() {
        User author = userWithRole(7L, User.Role.DRIVER);
        when(inspectionRepository.findWithDetailsById(1L)).thenReturn(Optional.of(inspectionWithOdometer(1L, author)));

        assertThatThrownBy(() -> inspectionService.getPhoto(1L, InspectionPhotoType.BEACON, author))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("beacon");

        verifyNoInteractions(fileStorageService);
    }

    // ------------------------------------------------------------ retención de fotos

    @Test
    void givenOldInspections_whenDeletePhotosBefore_thenTheFilesAreDeletedOnlyOnceTheTransactionCommits() {
        LocalDateTime cutoff = LocalDateTime.of(2025, 11, 26, 0, 0);
        when(inspectionRepository.findOdometerPhotoFilesBefore(cutoff)).thenReturn(List.of("odo1.jpg", "odo2.jpg"));
        when(inspectionRepository.findBeaconPhotoFilesBefore(cutoff)).thenReturn(List.of("beacon1.png"));
        when(inspectionRepository.findExteriorPhotoFilesBefore(cutoff)).thenReturn(List.of("ext1.jpg", "ext2.jpg"));
        when(inspectionRepository.findExteriorFrontPhotoFilesBefore(cutoff)).thenReturn(List.of("front1.jpg"));
        when(inspectionRepository.findExteriorLeftPhotoFilesBefore(cutoff)).thenReturn(List.of("left1.jpg"));
        when(inspectionRepository.findExteriorRightPhotoFilesBefore(cutoff)).thenReturn(List.of("right1.png"));
        when(inspectionRepository.findExteriorRearPhotoFilesBefore(cutoff)).thenReturn(List.of("rear1.jpg"));
        when(inspectionRepository.findReturnOdometerPhotoFilesBefore(cutoff)).thenReturn(List.of("vuelta1.jpg"));
        when(inspectionRepository.clearPhotosBefore(cutoff)).thenReturn(2);

        assertThat(inspectionService.deletePhotosBefore(cutoff)).isEqualTo(2);

        // Hasta el commit las filas aún podrían volver atrás: los ficheros no se tocan
        verifyNoInteractions(fileStorageService);
        commitTransaction();
        verify(fileStorageService).delete("odo1.jpg");
        verify(fileStorageService).delete("odo2.jpg");
        verify(fileStorageService).delete("beacon1.png");
        verify(fileStorageService).delete("ext1.jpg");
        verify(fileStorageService).delete("ext2.jpg");
        verify(fileStorageService).delete("front1.jpg");
        verify(fileStorageService).delete("left1.jpg");
        verify(fileStorageService).delete("vuelta1.jpg");
        verify(fileStorageService).delete("right1.png");
        verify(fileStorageService).delete("rear1.jpg");
    }

    @Test
    void givenTheTransactionRollsBack_whenDeletePhotosBefore_thenNoFileIsDeleted() {
        LocalDateTime cutoff = LocalDateTime.of(2025, 11, 26, 0, 0);
        when(inspectionRepository.findOdometerPhotoFilesBefore(cutoff)).thenReturn(List.of("odo1.jpg"));
        when(inspectionRepository.findBeaconPhotoFilesBefore(cutoff)).thenReturn(List.of());
        when(inspectionRepository.findExteriorPhotoFilesBefore(cutoff)).thenReturn(List.of("ext1.jpg"));
        when(inspectionRepository.clearPhotosBefore(cutoff)).thenReturn(1);

        inspectionService.deletePhotosBefore(cutoff);
        finishTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);

        verifyNoInteractions(fileStorageService);
    }

    @Test
    void givenNothingOld_whenDeletePhotosBefore_thenNoFileIsTouched() {
        LocalDateTime cutoff = LocalDateTime.of(2025, 11, 26, 0, 0);
        when(inspectionRepository.findOdometerPhotoFilesBefore(cutoff)).thenReturn(List.of());
        when(inspectionRepository.findBeaconPhotoFilesBefore(cutoff)).thenReturn(List.of());
        when(inspectionRepository.findExteriorPhotoFilesBefore(cutoff)).thenReturn(List.of());
        when(inspectionRepository.clearPhotosBefore(cutoff)).thenReturn(0);

        assertThat(inspectionService.deletePhotosBefore(cutoff)).isZero();
        commitTransaction();

        verifyNoInteractions(fileStorageService);
    }

    // ------------------------------------------------------------ utilidades

    private static User userWithRole(Long id, User.Role role) {
        User user = new User();
        user.setId(id);
        user.setRole(role);
        return user;
    }

    private static VehicleInspection inspectionWithOdometer(Long id, User driver) {
        VehicleInspection inspection = inspection(id, InspectionStatus.APPROVED);
        inspection.setDriver(driver);
        inspection.setOdometerPhotoPath("odo.jpg");
        return inspection;
    }

    private static FileStorageService.StoredFile storedJpeg() {
        return new FileStorageService.StoredFile(new ByteArrayResource(new byte[]{1, 2, 3}), MediaType.IMAGE_JPEG);
    }

    private static Sort newestFirst() {
        return Sort.by(Sort.Direction.DESC, "inspectionDate").and(Sort.by(Sort.Direction.DESC, "id"));
    }

    private static void commitTransaction() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    private static void finishTransaction(int status) {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(status));
    }

    private static InspectionCreateRequest request(Long vehicleId) {
        return request(vehicleId, true, true, true, "Rayón en la puerta");
    }

    private static InspectionCreateRequest request(
            Long vehicleId, boolean tiresOk, boolean lightsOk, boolean beaconV16Present, String damagesReported) {
        return new InspectionCreateRequest(
                vehicleId, 20000, tiresOk, lightsOk, beaconV16Present, damagesReported, true, true, true,
                FuelLevel.HALF, false);
    }

    /** Parte del vehículo 5 con el checklist correcto y sin daños: solo cambian el combustible y las sacas. */
    private static InspectionCreateRequest requestWith(FuelLevel fuelLevel, boolean sacksInside) {
        return new InspectionCreateRequest(
                5L, 20000, true, true, true, null, true, true, true, fuelLevel, sacksInside);
    }

    /** Lo mínimo para que createInspection llegue hasta el final con el vehículo 5 y la foto del cuentakilómetros. */
    private void stubPersistableInspection() {
        when(vehicleRepository.findById(5L)).thenReturn(Optional.of(vehicle()));
        when(fileStorageService.storeFile(odometer)).thenReturn("odo.jpg");
        when(inspectionRepository.save(any(VehicleInspection.class))).thenAnswer(call -> call.getArgument(0));
    }

    private static ShiftAssignment shiftWithVan(Long shiftId, Long vehicleId) {
        Vehicle assigned = new Vehicle();
        assigned.setId(vehicleId);
        ShiftAssignment shift = new ShiftAssignment();
        shift.setId(shiftId);
        shift.setVehicle(assigned);
        return shift;
    }

    private static VehicleInspection inspection(Long id, InspectionStatus status) {
        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(id);
        inspection.setStatus(status);
        return inspection;
    }

    private static Vehicle vehicle() {
        Vehicle vehicle = new Vehicle();
        vehicle.setId(5L);
        vehicle.setLicensePlate("1234-ABC");
        vehicle.setCurrentKilometers(15000);
        return vehicle;
    }

    private static MockMultipartFile photo(String name) {
        return new MockMultipartFile(name, name + ".jpg", "image/jpeg", new byte[]{1, 2, 3});
    }
}
