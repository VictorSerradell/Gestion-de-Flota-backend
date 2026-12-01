package com.company.nopar.controller;

import com.company.nopar.dto.InspectionCreateRequest;
import com.company.nopar.dto.InspectionResponse;
import com.company.nopar.dto.PageResponse;
import com.company.nopar.entity.InspectionPhotoType;
import com.company.nopar.entity.User;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.exception.ResourceNotFoundException;
import com.company.nopar.service.ExteriorPhotos;
import com.company.nopar.service.FileStorageService;
import com.company.nopar.service.InspectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;

@Tag(name = "Partes de inspección", description = "Parte matutino del conductor: alta, consulta y fotos")
@RestController
@RequestMapping("/api/v1/inspections")
@RequiredArgsConstructor
public class InspectionController {

    private final InspectionService inspectionService;

    /** Alta del parte de inspección: datos y checklist en la parte "data" (JSON) y las fotos como ficheros. */
    @Operation(summary = "Registra el parte matutino de un vehículo",
            description = "Multipart: la parte `data` es un JSON (Content-Type application/json) con kilómetros, checklist, combustible (`fuelLevel`: FULL, THREE_QUARTERS, HALF, QUARTER o RESERVE), sacas (`sacksInside`: true si hay sacas dentro de la furgoneta) y aceptaciones; `odometerPhoto` y las cuatro del exterior (`frontPhoto`, `leftPhoto`, `rightPhoto` y `rearPhoto`: frontal, lateral izquierdo, lateral derecho y trasera) son obligatorias; `beaconPhoto` es opcional. Solo se aceptan imágenes JPEG o PNG (se comprueba el contenido, no el nombre). El conductor sale del token. Queda APPROVED si el checklist es correcto y no se reportan daños; en otro caso SUBMITTED, pendiente de que un administrador lo revise. Si el conductor tiene turno ese día, la respuesta trae `shiftId` y `assignedVehicleMatches` (si la furgoneta del parte es la asignada); es solo informativo y nunca rechaza el parte.")
    @ApiResponse(responseCode = "400", description = "Datos no válidos o archivo que no es JPEG/PNG")
    @ApiResponse(responseCode = "404", description = "El vehículo no existe")
    @ApiResponse(responseCode = "409", description = "Kilómetros menores que los registrados, o vehículo en MAINTENANCE")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('DRIVER', 'ADMIN')")
    public ResponseEntity<InspectionResponse> createInspection(
            @Valid @RequestPart("data") InspectionCreateRequest request,
            @RequestPart("odometerPhoto") MultipartFile odometerPhoto,
            @RequestPart(value = "beaconPhoto", required = false) MultipartFile beaconPhoto,
            @RequestPart("frontPhoto") MultipartFile frontPhoto,
            @RequestPart("leftPhoto") MultipartFile leftPhoto,
            @RequestPart("rightPhoto") MultipartFile rightPhoto,
            @RequestPart("rearPhoto") MultipartFile rearPhoto,
            @AuthenticationPrincipal User currentUser // el conductor sale del token JWT, no lo envía el cliente
    ) {
        VehicleInspection savedInspection = inspectionService.createInspection(
                request, odometerPhoto, beaconPhoto,
                new ExteriorPhotos(frontPhoto, leftPhoto, rightPhoto, rearPhoto), currentUser
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(InspectionResponse.from(savedInspection));
    }

    /**
     * Una foto del parte: odometer, beacon, front, left, right, rear o return-odometer (la de la vuelta a base) (y exterior, la foto única de los partes antiguos). La ven el conductor que hizo el parte, los encargados y los administradores.
     * Se pide con la cabecera Authorization, así que un cliente web la descarga como blob en vez de usar
     * {@code <img src>} directamente. Es privada para la caché: solo la guarda el dispositivo de quien la pidió.
     */
    @Operation(summary = "Descarga una foto del parte",
            description = "Devuelve la imagen (image/jpeg o image/png). La ven el conductor que hizo el parte, los encargados y los administradores. La URL de cada foto viene en los campos `odometerPhotoUrl`, `beaconPhotoUrl` y `exteriorPhotoUrl` del parte (null si no se envió).")
    @ApiResponse(responseCode = "200", description = "La imagen",
            content = {
                    @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")),
                    @Content(mediaType = "image/png", schema = @Schema(type = "string", format = "binary"))})
    @ApiResponse(responseCode = "403", description = "Eres conductor y el parte lo hizo otro")
    @ApiResponse(responseCode = "404", description = "El parte no existe, no tiene esa foto o el tipo no es válido")
    @GetMapping("/{id}/photos/{type}")
    @PreAuthorize("hasAnyRole('DRIVER', 'MANAGER', 'ADMIN')")
    public ResponseEntity<Resource> getPhoto(
            @PathVariable Long id,
            @Parameter(description = "Foto que se pide", schema = @Schema(allowableValues = {"odometer", "beacon", "front", "left", "right", "rear", "return-odometer", "exterior"}))
            @PathVariable String type,
            @AuthenticationPrincipal User currentUser) {
        InspectionPhotoType photoType = InspectionPhotoType.fromSlug(type)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Tipo de foto no válido. Use odometer, beacon, front, left, right, rear, return-odometer o exterior"));
        FileStorageService.StoredFile photo = inspectionService.getPhoto(id, photoType, currentUser);
        return ResponseEntity.ok()
                .contentType(photo.mediaType())
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .body(photo.resource());
    }

    @Operation(summary = "Lista los partes del conductor autenticado", description = "Paginado, del más reciente al más antiguo.")
    @GetMapping("/driver/me")
    @PreAuthorize("hasRole('DRIVER')")
    public ResponseEntity<PageResponse<InspectionResponse>> getMyInspections(
            @AuthenticationPrincipal User currentUser,
            @RequestParam(defaultValue = PageResponse.DEFAULT_PAGE)
            @Min(value = 0, message = PageResponse.PAGE_MIN_MESSAGE) int page,
            @RequestParam(defaultValue = PageResponse.DEFAULT_SIZE)
            @Min(value = 1, message = PageResponse.SIZE_MIN_MESSAGE)
            @Max(value = PageResponse.MAX_SIZE, message = PageResponse.SIZE_MAX_MESSAGE) int size) {
        return ResponseEntity.ok(PageResponse.of(
                inspectionService.getInspectionsByDriver(currentUser.getId(), page, size), InspectionResponse::from));
    }
}
