package com.company.nopar.controller;

import com.company.nopar.entity.User;
import com.company.nopar.entity.Vehicle;
import com.company.nopar.entity.VehicleInspection;
import com.company.nopar.security.JwtAuthenticationFilter;
import com.company.nopar.security.JwtService;
import com.company.nopar.security.SecurityConfig;
import com.company.nopar.service.InspectionService;
import com.company.nopar.service.VehicleService;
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

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Los partes de una furgoneta traen el nombre de cada conductor que la usó y lo que declaró (sacas, combustible):
 * los ven administradores y encargados, nunca un conductor. Con la cadena de seguridad real.
 */
@WebMvcTest(FleetController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class FleetInspectionsAccessTest {

    private static final String PATH = "/api/v1/fleet/vehicles/10/inspections";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private VehicleService vehicleService;

    @MockitoBean
    private InspectionService inspectionService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    void givenADriver_whenListingTheInspectionsOfAVehicle_thenForbiddenAndNothingIsRead() throws Exception {
        mockMvc.perform(get(PATH).with(user(newUser(7L, "ana", User.Role.DRIVER))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(inspectionService);
    }

    @Test
    void givenAManager_whenListingTheInspectionsOfAVehicle_thenTheyAreListed() throws Exception {
        givenOneInspectionOfVehicle10();

        mockMvc.perform(get(PATH).param("page", "0").param("size", "20")
                        .with(user(newUser(8L, "lucia", User.Role.MANAGER))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].driverUsername").value("pedro"));
    }

    @Test
    void givenAnAdmin_whenListingTheInspectionsOfAVehicle_thenTheyAreListed() throws Exception {
        givenOneInspectionOfVehicle10();

        mockMvc.perform(get(PATH).param("page", "0").param("size", "20")
                        .with(user(newUser(9L, "root", User.Role.ADMIN))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].driverUsername").value("pedro"));
    }

    private void givenOneInspectionOfVehicle10() {
        Vehicle vehicle = new Vehicle();
        vehicle.setId(10L);
        vehicle.setLicensePlate("1234-ABC");

        VehicleInspection inspection = new VehicleInspection();
        inspection.setId(41L);
        inspection.setVehicle(vehicle);
        inspection.setDriver(newUser(5L, "pedro", User.Role.DRIVER));
        inspection.setStatus(VehicleInspection.InspectionStatus.APPROVED);
        when(inspectionService.getInspectionsByVehicle(10L, 0, 20))
                .thenReturn(new PageImpl<>(List.of(inspection), PageRequest.of(0, 20), 1));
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
