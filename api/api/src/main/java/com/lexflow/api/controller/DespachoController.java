package com.lexflow.api.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lexflow.api.dto.DespachoDTO;
import com.lexflow.api.service.DespachoService;

import lombok.Data;

/**
 * Solo lectura y solo del despacho propio. El alta la hace /api/auth/registro, que además
 * crea su administrador; el POST anterior dejaba despachos huérfanos a cualquier autenticado.
 */
@RestController
@RequestMapping("/api/despachos")
@Data
public class DespachoController {


    private final DespachoService despachoService;


    @GetMapping
    public ResponseEntity<List<DespachoDTO>> getAllDespachos(){
        return ResponseEntity.ok(despachoService.getPropio());
    }


    @GetMapping("/{id}")
    public ResponseEntity<DespachoDTO> getDespachoById(@PathVariable Long id){
        return despachoService.getDespacho(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
