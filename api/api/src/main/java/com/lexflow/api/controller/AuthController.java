package com.lexflow.api.controller;

import com.lexflow.api.dto.AuthResponse;
import com.lexflow.api.dto.LoginRequest;
import com.lexflow.api.dto.RegistroDespachoRequest;
import com.lexflow.api.security.LimitadorIntentos;
import com.lexflow.api.security.PoliticaCredenciales;
import com.lexflow.api.security.SeguridadConfig;
import com.lexflow.api.service.AuthService;
import com.lexflow.api.service.VerificacionCorreoService;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Locale;

import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final VerificacionCorreoService verificacion;
    private final LimitadorIntentos limitador;
    private final SeguridadConfig seguridad;
    private final PoliticaCredenciales politica;

    public AuthController(AuthService authService, VerificacionCorreoService verificacion,
                          LimitadorIntentos limitador, SeguridadConfig seguridad,
                          PoliticaCredenciales politica) {
        this.authService = authService;
        this.verificacion = verificacion;
        this.limitador = limitador;
        this.seguridad = seguridad;
        this.politica = politica;
    }

    public record Verificacion(String token) {}
    public record Reenvio(String email) {}

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@RequestBody LoginRequest request, HttpServletRequest http) {
        String correo = request.getEmail() == null ? "" : request.getEmail().strip().toLowerCase(Locale.ROOT);
        limitador.exigirCupo("login-ip", http.getRemoteAddr(), seguridad.getIntentosLogin());
        limitador.exigirCupo("login-correo", correo, seguridad.getIntentosLogin());
        try {
            var respuesta = ResponseEntity.ok(authService.login(request));
            // Un ingreso correcto no deja el cupo gastado para el siguiente.
            limitador.olvidar("login-ip", http.getRemoteAddr());
            limitador.olvidar("login-correo", correo);
            return respuesta;
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(AuthResponse.builder().mensaje(e.getMessage()).build());
        }
    }

    @PostMapping("/registro")
    public ResponseEntity<AuthResponse> registrarDespacho(@RequestBody RegistroDespachoRequest request,
                                                          HttpServletRequest http) {
        if (!StringUtils.hasText(request.getNombreDespacho()) || !StringUtils.hasText(request.getNombreAbogado())
                || !StringUtils.hasText(request.getEmail()) || !StringUtils.hasText(request.getPassword())) {
            return ResponseEntity.badRequest().body(AuthResponse.builder()
                    .mensaje("Se requieren despacho, abogado, correo y contraseña.").build());
        }
        String correo = request.getEmail().strip();
        if (!politica.correoValido(correo)) {
            return ResponseEntity.badRequest().body(AuthResponse.builder()
                    .mensaje("El correo no tiene un formato válido.").build());
        }
        String motivo = politica.motivoPasswordInvalida(request.getPassword());
        if (motivo != null) {
            return ResponseEntity.badRequest().body(AuthResponse.builder().mensaje(motivo).build());
        }
        limitador.exigirCupo("registro-ip", http.getRemoteAddr(), seguridad.getIntentosRegistroIp());
        limitador.exigirCupo("registro-correo", correo.toLowerCase(Locale.ROOT),
                seguridad.getIntentosRegistroIp());
        request.setEmail(correo);
        try {
            return ResponseEntity.ok(authService.registerNewDespacho(request));
        } catch (DataIntegrityViolationException ex) {
            if (ex.getMostSpecificCause() instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())) {
                return ResponseEntity.status(409).body(AuthResponse.builder().mensaje("Registro duplicado.").build());
            }
            throw ex;
        }
    }

    /** Confirma el correo con el enlace recibido. El mismo manejador sirve al enlace y al frontend. */
    @PostMapping("/verificar")
    public ResponseEntity<AuthResponse> verificar(@RequestBody Verificacion cuerpo) {
        return responderVerificacion(cuerpo == null ? null : cuerpo.token());
    }

    @GetMapping("/verificar")
    public ResponseEntity<AuthResponse> verificarPorEnlace(@RequestParam("token") String token) {
        return responderVerificacion(token);
    }

    /**
     * Vuelve a enviar el enlace. Responde siempre 204 para no revelar qué correos existen.
     */
    @PostMapping("/verificacion")
    public ResponseEntity<Void> reenviarVerificacion(@RequestBody Reenvio cuerpo, HttpServletRequest http) {
        limitador.exigirCupo("verificacion-ip", http.getRemoteAddr(), seguridad.getIntentosVerificacion());
        if (cuerpo != null && StringUtils.hasText(cuerpo.email())) {
            String correo = cuerpo.email().strip();
            limitador.exigirCupo("verificacion-correo", correo.toLowerCase(Locale.ROOT),
                    seguridad.getIntentosVerificacion());
            if (politica.correoValido(correo)) verificacion.enviarEnlace(correo);
        }
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<AuthResponse> responderVerificacion(String token) {
        if (verificacion.confirmar(token)) {
            return ResponseEntity.ok(AuthResponse.builder().mensaje("Correo confirmado.")
                    .correoVerificado(true).build());
        }
        return ResponseEntity.badRequest().body(AuthResponse.builder()
                .mensaje("El enlace de confirmación no es válido o ya caducó.").correoVerificado(false).build());
    }
}
