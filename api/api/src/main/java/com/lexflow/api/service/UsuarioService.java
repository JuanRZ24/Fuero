package com.lexflow.api.service;

import com.lexflow.api.billing.BillingService;
import com.lexflow.api.model.RolUsuario;
import com.lexflow.api.model.Usuario;
import com.lexflow.api.security.PoliticaCredenciales;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import com.lexflow.api.repository.UsuarioRepository;

import java.util.List;
import java.util.Optional;

@Service
public class UsuarioService {


    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final BillingService billingService;
    private final PoliticaCredenciales politica;

    public UsuarioService(UsuarioRepository usuarioRepository, PasswordEncoder passwordEncoder,
                          BillingService billingService, PoliticaCredenciales politica) {
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.billingService = billingService;
        this.politica = politica;
    }


    public List<Usuario> getAll(){
        return usuarioRepository.findAll();
    }


    public Optional <Usuario> getById(Long id){
        return usuarioRepository.findById(id);
    }

    @Transactional
    public Usuario save(Usuario usuario) {

        if (usuarioRepository.findByEmail(usuario.getEmail()).isPresent()) {
            throw new RuntimeException("Error: Ya existe un usuario con este correo.");
        }


        String encryptedPassword = passwordEncoder.encode(usuario.getPasswordHash());
        usuario.setPasswordHash(encryptedPassword);

        billingService.exigirCupoUsuario();
        usuario.setActivo(true);
        // Lombok deja el valor por defecto en el builder, no en el constructor vacío de Jackson.
        usuario.setCorreoVerificado(false);
        return usuarioRepository.save(usuario);
    }

    @Transactional
    public Optional<Usuario> update(Long id, Usuario updatedUser){

        return usuarioRepository.findById(id).map(existingUser -> {
            if (Boolean.TRUE.equals(updatedUser.getActivo()) && !Boolean.TRUE.equals(existingUser.getActivo())) {
                billingService.exigirCupoUsuario();
            }

            if (updatedUser.getNombre() != null){
                existingUser.setNombre(updatedUser.getNombre());
            }
            // El rol solo lo cambia un administrador, y nunca el suyo propio: de lo contrario
            // cualquier usuario autenticado se ascendía a ADMINISTRADOR con su propio token.
            if (updatedUser.getRol() != null && updatedUser.getRol() != existingUser.getRol()){
                exigirAdministrador();
                if (esElMismo(existingUser)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Un administrador no puede cambiar su propio rol.");
                }
                existingUser.setRol(updatedUser.getRol());
            }
            if (updatedUser.getActivo() != null){
                if (!Boolean.TRUE.equals(updatedUser.getActivo()) && esElMismo(existingUser)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Un administrador no puede desactivar su propia cuenta.");
                }
                existingUser.setActivo(updatedUser.getActivo());
            }

            return usuarioRepository.save(existingUser);
        });
    }

    @Transactional
    public boolean delete(Long id){

        return usuarioRepository.findById(id).map(existente -> {
            if (esElMismo(existente)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Un administrador no puede darse de baja a sí mismo.");
            }
            usuarioRepository.delete(existente);
            return true;
        }).orElse(false);
    }


    public List<Usuario> getByRole(RolUsuario rol) {
        return usuarioRepository.findByRol(rol);
    }

    /** El usuario autenticado de la petición en curso, o null fuera de una petición. */
    private Usuario llamante() {
        var autenticacion = SecurityContextHolder.getContext().getAuthentication();
        return autenticacion != null && autenticacion.getPrincipal() instanceof Usuario usuario ? usuario : null;
    }

    private boolean esElMismo(Usuario objetivo) {
        Usuario actual = llamante();
        return actual != null && actual.getId() != null && actual.getId().equals(objetivo.getId());
    }

    /** Segunda barrera: la regla de SecurityConfig ya restringe la ruta, esta protege al servicio. */
    private void exigirAdministrador() {
        Usuario actual = llamante();
        if (actual != null && actual.getRol() != RolUsuario.ADMINISTRADOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo un administrador cambia roles.");
        }
    }
}
