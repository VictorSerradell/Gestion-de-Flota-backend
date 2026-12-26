package com.company.flota.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class User implements UserDetails {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /** Una cuenta desactivada conserva su historial, pero no puede iniciar sesión ni usar la app. */
    @Column(nullable = false)
    private boolean enabled = true;

    /** El super administrador es un administrador que además puede desactivar y reactivar a otros usuarios. */
    @Column(name = "super_admin", nullable = false)
    private boolean superAdmin = false;

    /**
     * La contraseña la puso un administrador y su dueño aún no la ha cambiado. Los clientes piden cambiarla al entrar; el
     * servidor no bloquea el resto de la API, para que una app sin actualizar siga funcionando.
     */
    @Column(name = "must_change_password", nullable = false)
    private boolean mustChangePassword = false;

    public enum Role {
        /** Conductor. */
        DRIVER,
        /** Encargado: da la orden de subir a una ola (y confirma quién se ha enterado), sin ser administrador. */
        MANAGER,
        ADMIN
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // Convertimos el enum a String y le anteponemos "ROLE_"
        String roleName = "ROLE_" + role.name();
        return List.of(new SimpleGrantedAuthority(roleName));
    }

    @Override
    public boolean isAccountNonExpired() { return true; }

    @Override
    public boolean isAccountNonLocked() { return true; }

    @Override
    public boolean isCredentialsNonExpired() { return true; }

    @Override
    public boolean isEnabled() { return enabled; }
}