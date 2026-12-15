package com.lexflow.api.controller;

import com.lexflow.api.dto.AuthResponse;
import com.lexflow.api.dto.LoginRequest;
import com.lexflow.api.dto.RegistroDespachoRequest;
import com.lexflow.api.service.AuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@RequestBody LoginRequest request) {
        try {
            return ResponseEntity.ok(authService.login(request));
        } catch (RuntimeException e) {
            return ResponseEntity.badRequest().body(AuthResponse.builder().mensaje(e.getMessage()).build());
        }
    }

    @PostMapping("/registro")
    public ResponseEntity<AuthResponse> registrarDespacho(@RequestBody RegistroDespachoRequest request) {
        if (!StringUtils.hasText(request.getNombreDespacho()) || !StringUtils.hasText(request.getNombreAbogado())
                || !StringUtils.hasText(request.getEmail()) || !StringUtils.hasText(request.getPassword())) {
            return ResponseEntity.badRequest().body(AuthResponse.builder()
                    .mensaje("Se requieren despacho, abogado, correo y contraseña.").build());
        }
        try {
            return ResponseEntity.ok(authService.registerNewDespacho(request));
        } catch (DataIntegrityViolationException ex) {
            if (ex.getMostSpecificCause() instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())) {
                return ResponseEntity.status(409).body(AuthResponse.builder().mensaje("Registro duplicado.").build());
            }
            throw ex;
        }
    }
}
