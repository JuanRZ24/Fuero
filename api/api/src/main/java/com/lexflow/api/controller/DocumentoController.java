package com.lexflow.api.controller;

import com.lexflow.api.dto.DocumentoDTO;
import com.lexflow.api.dto.HistorialDocumentoDTO;
import com.lexflow.api.model.EstadoDoc;
import com.lexflow.api.service.DocumentoService;
import com.lexflow.api.service.RevisionDocumentoService;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documentos")
@RequiredArgsConstructor
public class DocumentoController {

    private final DocumentoService documentoService;
    private final RevisionDocumentoService revisiones;

    public record CambioEstado(EstadoDoc estado, String observaciones) {}

    @PutMapping("/{id}/estado")
    public ResponseEntity<Void> cambiarEstado(@PathVariable Long id, @RequestBody CambioEstado cambio) {
        revisiones.cambiarEstado(id, cambio.estado(), cambio.observaciones());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/historial")
    public List<HistorialDocumentoDTO> historial(@PathVariable Long id) {
        return revisiones.historial(id);
    }

    @GetMapping("/{id}/historial/{evento}/descargar")
    public Map<String, String> descargarVersion(@PathVariable Long id, @PathVariable Long evento) {
        return Map.of("url", revisiones.descargarVersion(id, evento));
    }

    @PostMapping(value = "/{id}/correccion", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DocumentoDTO subirCorreccion(@PathVariable Long id, @RequestParam MultipartFile archivo,
                                        @RequestParam(required = false) String observaciones) {
        return documentoService.subirCorreccion(id, archivo, observaciones);
    }

    @GetMapping
    public ResponseEntity<List<DocumentoDTO>> getAllDocumentos() {
        List<DocumentoDTO> lista = documentoService.getAll();
        return ResponseEntity.ok(lista);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentoDTO> uploadDocument(
            @RequestParam("asuntoId") Long asuntoId,
            @RequestParam("etapaId") Long etapaId,
            @RequestParam("archivo") MultipartFile archivo,
            @RequestParam(value = "descripcion", required = false) String descripcion) {
        DocumentoDTO dto = documentoService.createAndUploadDocument(asuntoId, etapaId, archivo, descripcion);
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentoDTO> getDocumentById(@PathVariable Long id) {
        try {
            DocumentoDTO dto = documentoService.getById(id);
            return ResponseEntity.ok(dto);
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/{id}/descargar")
    public ResponseEntity<Map<String, String>> getDownloadUrl(@PathVariable Long id) {
        try {
            String url = documentoService.getDownloadUrl(id);
            return ResponseEntity.ok(Map.of("url", url));
        } catch (Exception e) {
            System.err.println("❌ Error al generar URL: " + e.getMessage());
            return ResponseEntity.notFound().build();
        }
    }

}
