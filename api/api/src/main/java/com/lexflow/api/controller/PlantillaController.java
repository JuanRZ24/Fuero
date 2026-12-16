package com.lexflow.api.controller;

import com.lexflow.api.dto.PlantillaDTO;
import com.lexflow.api.service.PlantillaService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/plantillas")
@RequiredArgsConstructor
@SecurityRequirement(name = "bearerAuth") 
public class PlantillaController {

    private final PlantillaService plantillaService;

    // Las autoridades se emiten sin prefijo ROLE_ (Usuario.getAuthorities), igual que en SecurityConfig.
    @PreAuthorize("hasAnyAuthority('ADMINISTRADOR', 'COORDINADOR')")
    @PostMapping
    public ResponseEntity<PlantillaDTO> createPlantilla(@RequestBody PlantillaDTO dto) {
        return ResponseEntity.ok(plantillaService.createPlantilla(dto));
    }

    @PreAuthorize("hasAnyAuthority('ADMINISTRADOR', 'COORDINADOR', 'PROYECTISTA')")
    @GetMapping
    public ResponseEntity<List<PlantillaDTO>> getPlantillas() {
        return ResponseEntity.ok(plantillaService.getPlantillasByDespacho());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ADMINISTRADOR', 'COORDINADOR', 'PROYECTISTA')")
    public ResponseEntity<PlantillaDTO> getPlantillaById(@PathVariable Long id) {
        return ResponseEntity.ok(plantillaService.getById(id));
    }
}