package com.company.nopar.service;

import com.company.nopar.dto.InspectionCreateRequest;
import com.company.nopar.dto.InspectionReviewRequest;
import com.company.nopar.entity.InspectionPhotoType;
import com.company.nopar.entity.User;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.exception.InvalidFileException;
import com.company.nopar.exception.InvalidKilometersException;
import com.company.nopar.exception.InvalidStateException;
import com.company.nopar.exception.ResourceNotFoundException;
import com.company.nopar.repository.ShiftAssignmentRepository;
import com.company.nopar.repository.VehicleInspectionRepository;
import com.company.nopar.repository.VehicleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InspectionService {

    // Orden fijo (lo más reciente primero; el id desempata): el cliente no elige por qué columna ordenar
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "inspectionDate")
            .and(Sort.by(Sort.Direction.DESC, "id"));

    private final VehicleInspectionRepository inspectionRepository;
    private final VehicleRepository vehicleRepository;
    private final ShiftAssignmentRepository shiftRepository;
    private final FileStorageService fileStorageService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Parte matutino completo: kilómetros, checklist, fotos y aceptaciones.
     *
     * Estado inicial: APPROVED si todo el checklist es correcto y no se reporta ningún daño;
     * en cualquier otro caso queda en SUBMITTED, pendiente de que un administrador lo revise, y se avisa por push a
     * los administradores y a los encargados. La furgoneta no cambia de estado por sí sola: eso lo decide el
     * administrador al rechazar el parte.
     *
     * Un vehículo en MAINTENANCE no admite partes (409): hasta que un administrador lo ponga de nuevo
     * en servicio no puede salir a la ruta.
     *
     * Si el conductor tiene turno ese día, el parte lo enlaza y anota si la furgoneta es la asignada. Es solo
     * informativo: un parte de otra furgoneta, o de un conductor sin turno, se acepta igual.
     *
     * El combustible y las sacas también son informativos: no cambian el estado del parte, no avisan a nadie y no
     * tocan el estado de la furgoneta. Si el conductor declara sacas dentro, se guarda el id del parte anterior de la
     * furgoneta (si lo hay) para que los encargados vean quién las dejó.
     */
    @Transactional
    public VehicleInspection createInspection(
            InspectionCreateRequest request,
            MultipartFile odometerPhoto,
            MultipartFile beaconPhoto,
            ExteriorPhotos exterior,
            User driver
    ) {
        // 1. Verificar que el vehículo existe y está en servicio (en MAINTENANCE no se admiten partes) y que su
        //    cuentakilómetros no retrocede: un valor menor que el registrado es un error al teclear (o un intento
        //    de manipularlo). Si el dato guardado fuera el erróneo, un administrador lo corrige con
        //    PATCH /api/v1/fleet/vehicles/{id}/kilometers
        Vehicle vehicle = findVehicle(request.vehicleId());
        if (vehicle.getStatus() == Vehicle.VehicleStatus.MAINTENANCE) {
            throw new InvalidStateException("El vehículo " + vehicle.getLicensePlate()
                    + " está en mantenimiento y no admite partes hasta que un administrador cambie su estado");
        }
        if (request.kilometers() < vehicle.getCurrentKilometers()) {
            throw InvalidKilometersException.lowerThanRegistered(request.kilometers(), vehicle.getCurrentKilometers());
        }

        // 2. Las fotos del cuentakilómetros y las cuatro del exterior (frontal, lateral izquierdo, lateral derecho y
        //    trasera) son obligatorias; un fichero vacío cuenta como no enviado
        requirePhoto(odometerPhoto, "La foto del cuentakilómetros es obligatoria");
        requirePhoto(exterior == null ? null : exterior.front(), "La foto frontal de la furgoneta es obligatoria");
        requirePhoto(exterior.left(), "La foto del lateral izquierdo de la furgoneta es obligatoria");
        requirePhoto(exterior.right(), "La foto del lateral derecho de la furgoneta es obligatoria");
        requirePhoto(exterior.rear(), "La foto trasera de la furgoneta es obligatoria");

        // 3. Guardar los adjuntos. Si algo falla después, o la transacción se revierte, se borran del disco
        List<String> storedFiles = new ArrayList<>();
        deleteStoredFilesUnlessCommitted(storedFiles);
        String odometerPath = store(odometerPhoto, storedFiles);
        String beaconPath = store(beaconPhoto, storedFiles);
        String frontPath = store(exterior.front(), storedFiles);
        String leftPath = store(exterior.left(), storedFiles);
        String rightPath = store(exterior.right(), storedFiles);
        String rearPath = store(exterior.rear(), storedFiles);

        // 4. Actualizar los kilómetros actuales del vehículo y marcarlo en uso. Un vehículo DAMAGED conserva
        //    su estado: ese cambio lo decide un administrador, no el parte de un conductor
        vehicle.setCurrentKilometers(request.kilometers());
        if (vehicle.getStatus() == Vehicle.VehicleStatus.AVAILABLE) {
            vehicle.setStatus(Vehicle.VehicleStatus.IN_USE);
        }
        vehicleRepository.save(vehicle);

        // 5. Crear y guardar la inspección (parte matutino)
        VehicleInspection inspection = new VehicleInspection();
        inspection.setVehicle(vehicle);
        inspection.setDriver(driver);
        inspection.setKilometers(request.kilometers());
        inspection.setTiresOk(request.tiresOk());
        inspection.setLightsOk(request.lightsOk());
        inspection.setBeaconV16Present(request.beaconV16Present());
        inspection.setOdometerPhotoPath(odometerPath);
        inspection.setBeaconPhotoPath(beaconPath);
        inspection.setExteriorFrontPhotoPath(frontPath);
        inspection.setExteriorLeftPhotoPath(leftPath);
        inspection.setExteriorRightPhotoPath(rightPath);
        inspection.setExteriorRearPhotoPath(rearPath);
        inspection.setDamagesReported(request.damagesReported());
        inspection.setFuelLevel(request.fuelLevel());
        inspection.setSacksInside(request.sacksInside());
        if (Boolean.TRUE.equals(request.sacksInside())) {
            // Había sacas dentro: se guarda el parte anterior de la furgoneta para que un encargado vea quién las dejó
            inspectionRepository.findFirstByVehicleIdOrderByInspectionDateDescIdDesc(vehicle.getId())
                    .ifPresent(previous -> inspection.setPreviousInspectionId(previous.getId()));
        }
        inspection.setAcceptedExclusiveUse(request.acceptedExclusiveUse());
        inspection.setAcceptedLiability(request.acceptedLiability());
        inspection.setAcceptedCleanliness(request.acceptedCleanliness());
        inspection.setStatus(initialStatus(request));
        linkToShiftOfTheDay(inspection, driver, vehicle);

        VehicleInspection saved = inspectionRepository.save(inspection);
        // Un parte que espera revisión se avisa a administradores y encargados al confirmarse la transacción
        if (saved.getStatus() == VehicleInspection.InspectionStatus.SUBMITTED) {
            eventPublisher.publishEvent(InspectionSubmittedEvent.from(saved));
        }
        return saved;
    }

    private static void requirePhoto(MultipartFile photo, String message) {
        if (photo == null || photo.isEmpty()) {
            throw new InvalidFileException(message);
        }
    }

    /**
     * Enlace informativo con el cuadrante: si el conductor tenía turno el día del parte, guarda cuál era y si la
     * furgoneta del parte es la asignada en él. No bloquea nada; sin turno el parte queda sin enlace.
     */
    private void linkToShiftOfTheDay(VehicleInspection inspection, User driver, Vehicle vehicle) {
        shiftRepository.findByWorkDateAndDriverId(inspection.getInspectionDate().toLocalDate(), driver.getId())
                .ifPresent(shift -> {
                    inspection.setShiftId(shift.getId());
                    inspection.setMatchesAssignedVehicle(shift.getVehicle().getId().equals(vehicle.getId()));
                });
    }

    /**
     * Un administrador aprueba o rechaza una inspección pendiente (SUBMITTED).
     * Una inspección ya decidida no puede volver a revisarse.
     * Si se rechaza, el vehículo pasa a MAINTENANCE; si se aprueba, su estado no cambia.
     */
    @Transactional
    public VehicleInspection reviewInspection(Long inspectionId, InspectionReviewRequest.Decision decision, User reviewer) {
        VehicleInspection inspection = inspectionRepository.findWithDetailsById(inspectionId)
                .orElseThrow(() -> new ResourceNotFoundException("Inspección no encontrada con ID: " + inspectionId));

        if (inspection.getStatus() != VehicleInspection.InspectionStatus.SUBMITTED) {
            throw new InvalidStateException(
                    "La inspección " + inspectionId + " ya fue revisada (estado: " + inspection.getStatus() + ")");
        }

        boolean approved = decision == InspectionReviewRequest.Decision.APPROVED;
        inspection.setStatus(approved
                ? VehicleInspection.InspectionStatus.APPROVED
                : VehicleInspection.InspectionStatus.REJECTED);
        inspection.setReviewedBy(reviewer);
        inspection.setReviewedAt(LocalDateTime.now());

        if (!approved) {
            // Un parte rechazado deja el vehículo fuera de servicio hasta que se revise
            Vehicle vehicle = inspection.getVehicle();
            vehicle.setStatus(Vehicle.VehicleStatus.MAINTENANCE);
            vehicleRepository.save(vehicle);
        }

        return inspectionRepository.save(inspection);
    }

    /**
     * Una de las fotos de un parte. La ve un administrador, un encargado o el conductor que hizo el parte; cualquier otro
     * conductor recibe 403 (AccessDeniedException llega a Spring Security, igual que con @PreAuthorize).
     * 404 si el parte no existe o no tiene esa foto, o si el fichero ya no está en el disco.
     */
    @Transactional(readOnly = true)
    public FileStorageService.StoredFile getPhoto(Long inspectionId, InspectionPhotoType type, User actor) {
        VehicleInspection inspection = inspectionRepository.findWithDetailsById(inspectionId)
                .orElseThrow(() -> new ResourceNotFoundException("Inspección no encontrada con ID: " + inspectionId));

        requireAuthorOrStaff(inspection, actor);

        String storedName = type.storedNameOf(inspection);
        if (storedName == null) {
            throw new ResourceNotFoundException(
                    "La inspección " + inspectionId + " no tiene foto de tipo " + type.slug());
        }
        return fileStorageService.load(storedName);
    }

    @Transactional(readOnly = true)
    public Page<VehicleInspection> getAllInspections(int page, int size) {
        return inspectionRepository.findAll(newestFirst(page, size));
    }

    @Transactional(readOnly = true)
    public Page<VehicleInspection> getInspectionsByVehicle(Long vehicleId, int page, int size) {
        return inspectionRepository.findByVehicleId(vehicleId, newestFirst(page, size));
    }

    @Transactional(readOnly = true)
    public Page<VehicleInspection> getInspectionsByDriver(Long driverId, int page, int size) {
        return inspectionRepository.findByDriverId(driverId, newestFirst(page, size));
    }

    @Transactional(readOnly = true)
    public Page<VehicleInspection> getInspectionsByStatus(VehicleInspection.InspectionStatus status, int page, int size) {
        return inspectionRepository.findByStatus(status, newestFirst(page, size));
    }

    /**
     * Los partes anteriores que referencian los partes dados (los de una página de listado), por id y con su
     * conductor, en una sola consulta. Es lo que necesitan los encargados y los administradores para ver quién tuvo
     * antes la furgoneta; los endpoints del conductor no lo llaman. Sin ninguna referencia no consulta nada.
     */
    @Transactional(readOnly = true)
    public Map<Long, VehicleInspection> previousInspectionsOf(Collection<VehicleInspection> inspections) {
        Set<Long> ids = inspections.stream()
                .map(VehicleInspection::getPreviousInspectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return inspectionRepository.findWithDetailsByIdIn(ids).stream()
                .collect(Collectors.toMap(VehicleInspection::getId, Function.identity()));
    }

    private static void requireAuthorOrStaff(VehicleInspection inspection, User actor) {
        if (actor.getRole() == User.Role.ADMIN || actor.getRole() == User.Role.MANAGER) {
            return;
        }
        User author = inspection.getDriver();
        if (author == null || !Objects.equals(author.getId(), actor.getId())) {
            throw new AccessDeniedException(
                    "Solo el conductor que hizo el parte, un encargado o un administrador pueden ver sus fotos");
        }
    }

    private static PageRequest newestFirst(int page, int size) {
        return PageRequest.of(page, size, NEWEST_FIRST);
    }

    private static VehicleInspection.InspectionStatus initialStatus(InspectionCreateRequest request) {
        boolean checklistPassed = Boolean.TRUE.equals(request.tiresOk())
                && Boolean.TRUE.equals(request.lightsOk())
                && Boolean.TRUE.equals(request.beaconV16Present());
        boolean noDamagesReported = request.damagesReported() == null || request.damagesReported().isBlank();

        return checklistPassed && noDamagesReported
                ? VehicleInspection.InspectionStatus.APPROVED
                : VehicleInspection.InspectionStatus.SUBMITTED;
    }

    /**
     * Retención de las fotos: quita las de los partes anteriores a {@code cutoff} y borra sus ficheros del disco. El
     * parte (kilómetros, checklist, daños anotados, revisión) se conserva; solo desaparecen las imágenes, y la API
     * devuelve null en sus *PhotoUrl y 404 si se piden.
     *
     * Los ficheros se borran cuando la transacción termina en commit: si fallara, las filas conservarían sus fotos y
     * no quedarían referencias rotas. Devuelve cuántos partes se han quedado sin fotos.
     */
    @Transactional
    public int deletePhotosBefore(LocalDateTime cutoff) {
        List<String> files = new ArrayList<>();
        files.addAll(inspectionRepository.findOdometerPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findBeaconPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findExteriorPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findExteriorFrontPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findExteriorLeftPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findExteriorRightPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findExteriorRearPhotoFilesBefore(cutoff));
        files.addAll(inspectionRepository.findReturnOdometerPhotoFilesBefore(cutoff));
        int cleared = inspectionRepository.clearPhotosBefore(cutoff);
        deleteFilesAfterCommit(files);
        return cleared;
    }

    private void deleteFilesAfterCommit(List<String> files) {
        if (files.isEmpty()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    files.forEach(fileStorageService::delete);
                }
            });
        } else {
            files.forEach(fileStorageService::delete);
        }
    }

    private Vehicle findVehicle(Long vehicleId) {
        return vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Vehículo no encontrado con ID: " + vehicleId));
    }

    private String store(MultipartFile file, List<String> storedFiles) {
        String storedName = fileStorageService.storeFile(file);
        if (storedName != null) {
            storedFiles.add(storedName);
        }
        return storedName;
    }

    /** Los ficheros no forman parte de la transacción de BD: si esta no termina en commit, se borran a mano. */
    private void deleteStoredFilesUnlessCommitted(List<String> storedFiles) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    storedFiles.forEach(fileStorageService::delete);
                }
            }
        });
    }
}
