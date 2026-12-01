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
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class VehicleReturnService {

    private final VehicleRepository vehicleRepository;
    private final VehicleInspectionRepository inspectionRepository;
    private final VehicleReturnRepository returnRepository;
    private final FileStorageService fileStorageService;

    /**
     * Devolución del vehículo al acabar el turno: IN_USE pasa a AVAILABLE, o a MAINTENANCE si se reportan daños
     * (igual que cuando se rechaza un parte: queda fuera de servicio hasta que un administrador lo revise).
     *
     * Puede devolverlo quien hizo el último parte del vehículo, o un administrador (por si alguien olvidó hacerlo).
     * Los kilómetros finales no pueden ser menores que los registrados.
     *
     * La foto del cuentakilómetros es obligatoria, también cuando devuelve un administrador. La devolución cierra el
     * último parte del vehículo: en él se anotan la hora, los kilómetros finales y la foto, para verlos junto a los
     * de la mañana. Si el vehículo no tuviera ningún parte (un administrador lo puso en uso a mano) no hay dónde
     * guardar la foto y la devolución se registra sin ella.
     *
     * La respuesta sobre las sacas se anota en ese mismo parte (`sacksReturned`). Es informativa: no cambia el estado
     * de la furgoneta ni avisa a nadie.
     */
    @Transactional
    public VehicleReturn returnVehicle(Long vehicleId, VehicleReturnRequest request, MultipartFile odometerPhoto, User actor) {
        // Fila bloqueada: dos devoluciones simultáneas (p. ej. un doble toque en el móvil) no pueden ganar las dos
        Vehicle vehicle = vehicleRepository.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Vehículo no encontrado con ID: " + vehicleId));

        VehicleInspection lastReport = inspectionRepository
                .findFirstByVehicleIdOrderByInspectionDateDescIdDesc(vehicleId).orElse(null);
        requireHolderOrAdmin(lastReport, actor);

        if (vehicle.getStatus() != Vehicle.VehicleStatus.IN_USE) {
            throw new InvalidStateException(
                    "El vehículo " + vehicleId + " no está en uso (estado: " + vehicle.getStatus() + ")");
        }
        if (request.kilometers() < vehicle.getCurrentKilometers()) {
            throw InvalidKilometersException.lowerThanRegistered(request.kilometers(), vehicle.getCurrentKilometers());
        }
        if (odometerPhoto == null || odometerPhoto.isEmpty()) {
            throw new InvalidFileException("La foto del cuentakilómetros es obligatoria");
        }

        String damages = request.damagesReported() == null || request.damagesReported().isBlank()
                ? null
                : request.damagesReported().strip();

        // La foto se guarda antes que nada: si no es una imagen válida no se cambia ni el vehículo
        VehicleReturn vehicleReturn = new VehicleReturn();
        String photoPath = lastReport == null ? null : storeOdometerPhoto(odometerPhoto);

        vehicle.setCurrentKilometers(request.kilometers());
        vehicle.setStatus(damages == null ? Vehicle.VehicleStatus.AVAILABLE : Vehicle.VehicleStatus.MAINTENANCE);
        vehicleRepository.save(vehicle);

        vehicleReturn.setVehicle(vehicle);
        vehicleReturn.setReturnedBy(actor);
        vehicleReturn.setKilometers(request.kilometers());
        vehicleReturn.setDamagesReported(damages);
        VehicleReturn saved = returnRepository.save(vehicleReturn);

        if (lastReport != null) {
            closeReport(lastReport, saved, photoPath, request.sacksReturned());
        }
        return saved;
    }

    /** Anota la vuelta en el parte que cierra. Si ya tenía una (la furgoneta volvió a ponerse en uso a mano), la sustituye. */
    private void closeReport(VehicleInspection report, VehicleReturn vehicleReturn, String photoPath, Boolean sacksReturned) {
        String previousPhoto = report.getReturnOdometerPhotoPath();
        report.setReturnedAt(vehicleReturn.getReturnedAt());
        report.setReturnKilometers(vehicleReturn.getKilometers());
        report.setReturnOdometerPhotoPath(photoPath);
        report.setSacksReturned(sacksReturned);
        inspectionRepository.save(report);
        if (previousPhoto != null) {
            deleteFileAfterCommit(previousPhoto);
        }
    }

    /** Los ficheros no forman parte de la transacción de BD: si esta no termina en commit, se borra el guardado. */
    private String storeOdometerPhoto(MultipartFile odometerPhoto) {
        String storedName = fileStorageService.storeFile(odometerPhoto);
        if (storedName != null && TransactionSynchronizationManager.isSynchronizationActive()) {
            List<String> stored = new ArrayList<>(List.of(storedName));
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        stored.forEach(fileStorageService::delete);
                    }
                }
            });
        }
        return storedName;
    }

    private void deleteFileAfterCommit(String storedName) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    fileStorageService.delete(storedName);
                }
            });
        } else {
            fileStorageService.delete(storedName);
        }
    }

    private void requireHolderOrAdmin(VehicleInspection lastReport, User actor) {
        if (actor.getRole() == User.Role.ADMIN) {
            return;
        }
        boolean isHolder = lastReport != null && Objects.equals(lastReport.getDriver().getId(), actor.getId());
        if (!isHolder) {
            // AccessDeniedException llega a Spring Security, que responde 403 igual que con @PreAuthorize
            throw new AccessDeniedException(
                    "Solo quien hizo el último parte del vehículo, o un administrador, puede devolverlo");
        }
    }
}
