package com.company.flota.controller;

import com.company.flota.dto.ShiftCreateRequest;
import com.company.flota.dto.ShiftUpdateRequest;
import com.company.flota.entity.ShiftAssignment;
import com.company.flota.entity.User;
import com.company.flota.entity.Vehicle;
import com.company.flota.entity.Wave;
import com.company.flota.exception.DuplicateResourceException;
import com.company.flota.exception.InvalidRequestException;
import com.company.flota.exception.InvalidStateException;
import com.company.flota.exception.ResourceNotFoundException;
import com.company.flota.security.JwtService;
import com.company.flota.service.ShiftService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminShiftController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminShiftControllerTest {

    private static final String URL = "/api/v1/admin/shifts";

    private static final String VALID_BODY = """
            {"workDate": "2026-11-19", "waveId": 1, "driverId": 2, "vehicleId": 3}
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ShiftService shiftService;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void givenValidRequest_whenCreateShift_thenCreatedWithThePublicView() throws Exception {
        when(shiftService.createShift(any(), any(), anyBoolean())).thenReturn(shift(4L));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(4))
                .andExpect(jsonPath("$.workDate").value("2026-11-19"))
                .andExpect(jsonPath("$.waveName").value("Ola 1"))
                .andExpect(jsonPath("$.waveStartTime", startsWith("09:30")))
                .andExpect(jsonPath("$.driverUsername").value("driver1"))
                .andExpect(jsonPath("$.vehicleLicensePlate").value("1111AAA"))
                .andExpect(jsonPath("$.driver").doesNotExist())
                .andExpect(jsonPath("$..password").isEmpty());

        verify(shiftService).createShift(eq(new ShiftCreateRequest(LocalDate.of(2026, 11, 19), 1L, 2L, 3L)), any(), eq(true));
    }

    @Test
    void givenEmptyBody_whenCreateShift_thenBadRequestWithFieldErrors() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Datos no válidos"))
                .andExpect(jsonPath("$.errors.workDate").value("La fecha es obligatoria"))
                .andExpect(jsonPath("$.errors.waveId").value("El ID de la ola es obligatorio"))
                .andExpect(jsonPath("$.errors.driverId").value("El ID del conductor es obligatorio"))
                .andExpect(jsonPath("$.errors.vehicleId").value("El ID del vehículo es obligatorio"));

        verifyNoInteractions(shiftService);
    }

    @Test
    void givenMalformedDate_whenCreateShift_thenBadRequestWithoutCallingTheService() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"workDate": "19/11/2026", "waveId": 1, "driverId": 2, "vehicleId": 3}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Cuerpo no válido"));

        verifyNoInteractions(shiftService);
    }

    @Test
    void givenUnknownWaveDriverOrVehicle_whenCreateShift_thenNotFound() throws Exception {
        when(shiftService.createShift(any(), any(), anyBoolean()))
                .thenThrow(new ResourceNotFoundException("Ola no encontrada con ID: 1"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Recurso no encontrado"));
    }

    @Test
    void givenAUserWhoIsNotADriver_whenCreateShift_thenBadRequestWithTheReason() throws Exception {
        when(shiftService.createShift(any(), any(), anyBoolean()))
                .thenThrow(new InvalidRequestException("El usuario admin1 no es un conductor"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Datos no válidos"))
                .andExpect(jsonPath("$.detail").value("El usuario admin1 no es un conductor"));
    }

    @Test
    void givenDriverOrVehicleAlreadyAssigned_whenCreateShift_thenConflict() throws Exception {
        when(shiftService.createShift(any(), any(), anyBoolean()))
                .thenThrow(new DuplicateResourceException("El conductor o la furgoneta ya tienen un turno ese día"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Recurso duplicado"));
    }

    @Test
    void givenVehicleOutOfService_whenCreateShift_thenConflictWithTheReason() throws Exception {
        when(shiftService.createShift(any(), any(), anyBoolean())).thenThrow(new InvalidStateException(
                "El vehículo 1111AAA está en mantenimiento y no se puede asignar a un turno hasta que un administrador cambie su estado"));

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Estado no válido"))
                .andExpect(jsonPath("$.detail").value(startsWith("El vehículo 1111AAA está en mantenimiento")));
    }

    @Test
    void givenSomeFields_whenUpdateShift_thenTheServiceReceivesOnlyThose() throws Exception {
        when(shiftService.updateShift(eq(4L), any(), anyBoolean())).thenReturn(shift(4L));

        mockMvc.perform(patch(URL + "/4").contentType(MediaType.APPLICATION_JSON).content("""
                        {"vehicleId": 9}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(4));

        verify(shiftService).updateShift(eq(4L), eq(new ShiftUpdateRequest(null, null, null, 9L)), eq(true));
    }

    @Test
    void givenNoChanges_whenUpdateShift_thenBadRequest() throws Exception {
        when(shiftService.updateShift(eq(4L), any(), anyBoolean()))
                .thenThrow(new InvalidRequestException("No se ha indicado ningún cambio"));

        mockMvc.perform(patch(URL + "/4").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("No se ha indicado ningún cambio"));
    }

    @Test
    void givenBusyDriverOrVehicle_whenUpdateShift_thenConflict() throws Exception {
        when(shiftService.updateShift(eq(4L), any(), anyBoolean()))
                .thenThrow(new DuplicateResourceException("El conductor o la furgoneta ya tienen un turno ese día"));

        mockMvc.perform(patch(URL + "/4").contentType(MediaType.APPLICATION_JSON).content("""
                        {"workDate": "2026-11-20"}
                        """))
                .andExpect(status().isConflict());
    }

    @Test
    void givenVehicleOutOfService_whenUpdateShift_thenConflictWithTheReason() throws Exception {
        when(shiftService.updateShift(eq(4L), any(), anyBoolean())).thenThrow(new InvalidStateException(
                "El vehículo 2222BBB está dañado y no se puede asignar a un turno hasta que un administrador cambie su estado"));

        mockMvc.perform(patch(URL + "/4").contentType(MediaType.APPLICATION_JSON).content("""
                        {"vehicleId": 9}
                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Estado no válido"))
                .andExpect(jsonPath("$.detail").value(startsWith("El vehículo 2222BBB está dañado")));
    }

    @Test
    void givenUnknownShift_whenUpdateShift_thenNotFound() throws Exception {
        when(shiftService.updateShift(eq(9L), any(), anyBoolean()))
                .thenThrow(new ResourceNotFoundException("Turno no encontrado con ID: 9"));

        mockMvc.perform(patch(URL + "/9").contentType(MediaType.APPLICATION_JSON).content("""
                        {"vehicleId": 9}
                        """))
                .andExpect(status().isNotFound());
    }

    @Test
    void givenExistingShift_whenDeleteShift_thenNoContent() throws Exception {
        mockMvc.perform(delete(URL + "/4"))
                .andExpect(status().isNoContent());

        verify(shiftService).deleteShift(4L, true);
    }

    @Test
    void givenUnknownShift_whenDeleteShift_thenNotFound() throws Exception {
        doThrow(new ResourceNotFoundException("Turno no encontrado con ID: 9")).when(shiftService).deleteShift(9L, true);

        mockMvc.perform(delete(URL + "/9"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Recurso no encontrado"));
    }

    @Test
    void givenNotifyDriverFalse_whenCreateShift_thenTheServiceIsToldNotToNotify() throws Exception {
        when(shiftService.createShift(any(), any(), anyBoolean())).thenReturn(shift(4L));

        mockMvc.perform(post(URL).param("notifyDriver", "false").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated());

        verify(shiftService).createShift(any(), any(), eq(false));
    }

    @Test
    void givenNotifyDriverFalse_whenUpdateShift_thenTheServiceIsToldNotToNotify() throws Exception {
        when(shiftService.updateShift(eq(4L), any(), anyBoolean())).thenReturn(shift(4L));

        mockMvc.perform(patch(URL + "/4").param("notifyDriver", "false").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleId\": 9}"))
                .andExpect(status().isOk());

        verify(shiftService).updateShift(eq(4L), any(), eq(false));
    }

    @Test
    void givenNotifyDriverFalse_whenDeleteShift_thenTheServiceIsToldNotToNotify() throws Exception {
        mockMvc.perform(delete(URL + "/4").param("notifyDriver", "false"))
                .andExpect(status().isNoContent());

        verify(shiftService).deleteShift(4L, false);
    }

    private static ShiftAssignment shift(Long id) {
        Wave wave = new Wave();
        wave.setId(1L);
        wave.setName("Ola 1");
        wave.setStartTime(LocalTime.of(9, 30));
        User driver = new User();
        driver.setId(2L);
        driver.setUsername("driver1");
        driver.setPassword("not-a-real-hash");
        driver.setRole(User.Role.DRIVER);
        Vehicle van = new Vehicle();
        van.setId(3L);
        van.setLicensePlate("1111AAA");

        ShiftAssignment shift = new ShiftAssignment();
        shift.setId(id);
        shift.setWorkDate(LocalDate.of(2026, 11, 19));
        shift.setWave(wave);
        shift.setDriver(driver);
        shift.setVehicle(van);
        return shift;
    }
}
