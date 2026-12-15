package com.lexflow.api.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.lexflow.api.model.Despacho;
import com.lexflow.api.service.DespachoService;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.util.StringUtils;
import lombok.Data;

@RestController
@RequestMapping("/api/despachos")
@Data
public class DespachoController {
    

    private final DespachoService despachoService;


    @GetMapping
    public ResponseEntity<List<Despacho>> getAllDespachos(){
        List<Despacho> despachos = despachoService.getAll();
        return ResponseEntity.ok(despachos);
    }


    @GetMapping("/{id}")
    public ResponseEntity<Despacho> getDespachoById(@PathVariable Long id){
        return despachoService.getDespacho(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }


    @PostMapping
    public ResponseEntity<Despacho> createDespacho(@RequestBody Despacho nuevoDespacho){
        if (!StringUtils.hasText(nuevoDespacho.getNombre())) {
            return ResponseEntity.badRequest().build();
        }
        Despacho despacho = Despacho.builder().nombre(nuevoDespacho.getNombre())
                .rfc(nuevoDespacho.getRfc()).build();
        return ResponseEntity.status(HttpStatus.CREATED).body(despachoService.saveDespacho(despacho));
    }
}
