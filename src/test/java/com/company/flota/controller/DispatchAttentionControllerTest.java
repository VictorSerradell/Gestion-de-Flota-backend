package com.company.flota.controller;

import com.company.flota.entity.User;
import com.company.flota.security.JwtAuthenticationFilter;
import com.company.flota.security.JwtService;
import com.company.flota.security.SecurityConfig;
import com.company.flota.service.AttentionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Con la cadena de seguridad real: las alertas del día son de los encargados y los administradores. */
@WebMvcTest(DispatchAttentionController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DispatchAttentionControllerTest {

    private static final String URL = "/api/v1/dispatch/attention";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AttentionService attentionService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    void givenNoToken_whenGetAttention_thenUnauthorized() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(attentionService);
    }

    @Test
    void givenADriver_whenGetAttention_thenForbidden() throws Exception {
        mockMvc.perform(get(URL).with(user(newUser(2L, "ana", User.Role.DRIVER))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(attentionService);
    }

    @Test
    void givenAManager_whenGetAttention_thenBothListsWithoutInternalIds() throws Exception {
        when(attentionService.snapshot()).thenReturn(new AttentionService.Snapshot(
                List.of(new AttentionService.MissingInspection(11L, 7L, "pedro", "1234ABC", "Ola 1", LocalTime.of(9, 30))),
                List.of(new AttentionService.UnreturnedVehicle(41L, 8L, "ana", "5678DEF", LocalDateTime.of(2026, 12, 2, 9, 50)))));

        mockMvc.perform(get(URL).with(user(newUser(5L, "encargado1", User.Role.MANAGER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.missingInspections[0].shiftId").value(11))
                .andExpect(jsonPath("$.missingInspections[0].driverUsername").value("pedro"))
                .andExpect(jsonPath("$.missingInspections[0].licensePlate").value("1234ABC"))
                .andExpect(jsonPath("$.missingInspections[0].waveName").value("Ola 1"))
                .andExpect(jsonPath("$.missingInspections[0].waveStartTime").exists())
                .andExpect(jsonPath("$.missingInspections[0].driverId").doesNotExist())
                .andExpect(jsonPath("$.unreturnedVehicles[0].inspectionId").value(41))
                .andExpect(jsonPath("$.unreturnedVehicles[0].driverUsername").value("ana"))
                .andExpect(jsonPath("$.unreturnedVehicles[0].licensePlate").value("5678DEF"))
                .andExpect(jsonPath("$.unreturnedVehicles[0].since").exists())
                .andExpect(jsonPath("$.unreturnedVehicles[0].driverId").doesNotExist());
    }

    @Test
    void givenAnAdminAndNothingPending_whenGetAttention_thenEmptyLists() throws Exception {
        when(attentionService.snapshot()).thenReturn(new AttentionService.Snapshot(List.of(), List.of()));

        mockMvc.perform(get(URL).with(user(newUser(1L, "admin1", User.Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.missingInspections").isEmpty())
                .andExpect(jsonPath("$.unreturnedVehicles").isEmpty());
    }

    private static User newUser(Long id, String username, User.Role role) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setPassword("not-a-real-hash");
        user.setRole(role);
        return user;
    }
}
