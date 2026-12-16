package com.lexflow.api.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.hibernate.annotations.TenantId;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;



@Entity
@Table(name = "usuarios")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder

@org.hibernate.annotations.SQLDelete(sql = "UPDATE usuarios SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@org.hibernate.annotations.SQLRestriction("deleted_at IS NULL")
public class Usuario implements UserDetails {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;


    @TenantId
    @Column(name = "despacho_id")
    private Long despachoId;

    // ✅ 2. La relación JPA: Esta es SOLO PARA LEER (usuario.getDespacho().getNombre())
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "despacho_id", insertable = false, updatable = false)
    @JsonIgnore
    private Despacho despacho;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false, unique = true)
    private String email;

    // Se acepta al dar de alta un usuario, pero nunca se devuelve: la respuesta llevaba el bcrypt.
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RolUsuario rol;

    @JsonIgnore
    @Column(name = "google_refresh_token")
    private String googleRefreshToken;

    @Column(nullable = false)
    @Builder.Default
    private Boolean activo = true;

    // Sin correo confirmado no hay prueba gratis: era la única barrera contra pruebas ilimitadas.
    // Solo de lectura en el JSON: si el alta pudiera marcarlo, la confirmación no serviría de nada.
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    @Column(name = "correo_verificado", nullable = false)
    @Builder.Default
    private Boolean correoVerificado = false;

    // Se guarda la huella SHA-256 del enlace, no el enlace: leer la tabla no confirma cuentas.
    @JsonIgnore
    @Column(name = "token_verificacion")
    private String tokenVerificacion;

    @JsonIgnore
    @Column(name = "token_verificacion_expira")
    private Instant tokenVerificacionExpira;
    
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
    
    // Lo que sigue es el contrato de UserDetails, no datos del usuario: fuera del JSON.
    // «password» repetía el hash y «username», «enabled» y «authorities» duplican email, activo y rol.
    @JsonIgnore
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        // Le pasamos el rol a Spring Security para que sepa si es Admin, Abogado, etc.
        return List.of(new SimpleGrantedAuthority(rol.name()));
    }

    @JsonIgnore
    @Override
    public String getPassword() {
        return this.passwordHash; // O el nombre que le hayas puesto a tu campo de contraseña
    }

    @JsonIgnore
    @Override
    public String getUsername() {
        return this.email; // En LexFlow, el email es el usuario
    }

    @JsonIgnore
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @JsonIgnore
    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @JsonIgnore
    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @JsonIgnore
    @Override
    public boolean isEnabled() {
        return this.activo; // Tu campo booleano que dice si el usuario está activo
    }
}
