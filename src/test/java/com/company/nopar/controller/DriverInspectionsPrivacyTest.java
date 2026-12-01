package com.company.nopar.controller;

import com.company.nopar.entity.FuelLevel;
import com.company.nopar.entity.User;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.security.JwtAuthenticationFilter;
import com.company.nopar.security.JwtService;
import com.company.nopar.security.SecurityConfig;
import com.company.nopar.service.InspectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Privacidad entre conductores: el que lista sus propios partes (con la cadena de seguridad real) ve el combustible y
 * las sacas que declaró, pero nunca quién tuvo antes la furgoneta ni el id de ese parte anterior.
 */
@WebMvcTest(InspectionController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DriverInspectionsPrivacyTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InspectionService inspectionService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    void givenSacksInside_whenADriverListsHisInspections_thenNoPreviousUseAndNoPreviousId() throws Exception {
        User driver = newDriver(7L, "ana");
        VehicleInspection mine = inspection(driver);
        mine.setFuelLevel(FuelLevel.QUARTER);
        mine.setSacksInside(true);
        mine.setPreviousInspectionId(40L);
        when(inspectionService.getInspectionsByDriver(7L, 0, 20))
                .thenReturn(new PageImpl<>(List.of(mine), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/inspections/driver/me").with(user(driver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].fuelLevel").value("QUARTER"))
                .andExpect(jsonPath("$.content[0].sacksInside").value(true))
                .andExpect(jsonPath("$.content[0].previousUse").doesNotExist())
                .andExpect(jsonPath("$.content[0].previousInspectionId").doesNotExist());

        verify(inspectionService, never()).previousInspectionsOf(any());
    }

    private static User newDriver(Long id, String username) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setPassword("not-a-real-hash");
        user.setRole(User.Role.DRIVER);
        return user;
    }

    private static VehicleInspection inspection(User driver) {
        Vehicle vehicle = new Vehicle();
        vehicle.setId(5L);
        vehicle.setLicensePlate("1234-ABC");

        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(41L);
        inspection.setVehicle(vehicle);
        inspection.setDriver(driver);
        inspection.setKilometers(15000);
        inspection.setStatus(VehicleInspection.InspectionStatus.APPROVED);
        return inspection;
    }
}
