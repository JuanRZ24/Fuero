package com.lexflow.api.repository;

import com.lexflow.api.model.RolUsuario;
import com.lexflow.api.model.Usuario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UsuarioRepository extends JpaRepository<Usuario, Long> {
    long countByActivoTrue();

    Optional<Usuario> findByEmail(String email);

    List<Usuario> findByRol(RolUsuario rol);

    // Una cuenta desactivada no entra ni con contraseña correcta ni con un token aún vigente:
    // de lo contrario el cupo de asientos del plan no sería exigible.
    @Query(value = "SELECT * FROM usuarios WHERE email = :email AND deleted_at IS NULL AND activo = true",
            nativeQuery = true)
    Optional<Usuario> findByEmailForLogin(@Param("email") String email);

    // La sesión de registro se abre antes de que exista el despacho. Solo para su primer usuario.
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT INTO usuarios (despacho_id, nombre, email, password_hash, rol, activo)
            VALUES (:despacho, :nombre, :email, :hash, 'ADMINISTRADOR', true)
            """, nativeQuery = true)
    void insertarAdministradorInicial(@Param("despacho") Long despacho, @Param("nombre") String nombre,
                                      @Param("email") String email, @Param("hash") String hash);
    
}
