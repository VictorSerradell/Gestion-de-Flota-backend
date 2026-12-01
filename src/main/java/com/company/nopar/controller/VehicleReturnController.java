package com.company.nopar.controller;

import com.company.nopar.dto.VehicleReturnRequest;
import com.company.nopar.dto.VehicleReturnResponse;
import com.company.nopar.entity.User;
import com.company.nopar.entity.VehicleReturn;
import com.company.nopar.service.VehicleReturnService;
import com.company.nopar.exception.InvalidRequestException;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Flota", description = "Vehículos, sus partes y su devolución")
@RestController
@RequestMapping("/api/v1/fleet/vehicles")
@RequiredArgsConstructor
public class VehicleReturnController {

    private final VehicleReturnService vehicleReturnService;

    /**
     * Devolución del vehículo al acabar el turno. Solo quien hizo el último parte, o un administrador.
     * Con daños el vehículo pasa a MAINTENANCE; sin ellos, a AVAILABLE.
     */
    @Operation(summary = "Devuelve el vehículo al acabar el turno",
            description = "Multipart: la parte `data` es un JSON (Content-Type application/json) con los kilómetros finales, los daños (si los hay) y `sacksReturned` (true si ha entregado las sacas en la base; obligatorio); `odometerPhoto` es la foto del cuentakilómetros, obligatoria (JPEG o PNG; se comprueba el contenido, no el nombre). Solo quien hizo el último parte del vehículo, o un administrador. Sin daños el vehículo pasa a AVAILABLE; con daños, a MAINTENANCE. Los kilómetros no pueden ser menores que los registrados. La hora, los kilómetros y la foto se anotan en el último parte del vehículo (`returnedAt`, `returnKilometers` y `returnOdometerPhotoUrl`), junto con `sacksReturned`.")
    @ApiResponse(responseCode = "400", description = "Datos no válidos, falta la foto o el archivo no es JPEG/PNG")
    @ApiResponse(responseCode = "403", description = "El último parte del vehículo lo hizo otro conductor")
    @ApiResponse(responseCode = "404", description = "El vehículo no existe")
    @ApiResponse(responseCode = "409", description = "El vehículo no está en uso, o los kilómetros son menores que los registrados")
    @PostMapping(value = "/{vehicleId}/return", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('DRIVER', 'ADMIN')")
    public ResponseEntity<VehicleReturnResponse> returnVehicle(
            @PathVariable Long vehicleId,
            @Valid @RequestPart("data") VehicleReturnRequest request,
            @RequestPart("odometerPhoto") MultipartFile odometerPhoto,
            @AuthenticationPrincipal User currentUser // quien devuelve sale del token JWT, no lo envía el cliente
    ) {
        VehicleReturn saved = vehicleReturnService.returnVehicle(vehicleId, request, odometerPhoto, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(VehicleReturnResponse.from(saved));
    }

    /**
     * La app anterior mandaba la devolución como JSON, sin foto. Se rechaza con un mensaje que dice qué hacer, en vez
     * del 415 genérico que saldría de no tener este método.
     */
    @Hidden
    @PostMapping(value = "/{vehicleId}/return", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAnyRole('DRIVER', 'ADMIN')")
    public ResponseEntity<VehicleReturnResponse> returnVehicleWithoutPhoto(@PathVariable Long vehicleId) {
        throw new InvalidRequestException(
                "La devolución del vehículo lleva ahora la foto del cuentakilómetros: actualiza la app");
    }
}
