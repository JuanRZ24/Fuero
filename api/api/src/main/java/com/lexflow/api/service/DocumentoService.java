package com.lexflow.api.service;

import com.lexflow.api.dto.DocumentoDTO;
import com.lexflow.api.model.*;
import com.lexflow.api.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import lombok.RequiredArgsConstructor;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import lombok.extern.slf4j.Slf4j; 

import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentoService {

    private final DocumentoRepository documentoRepository;
    private final AsuntoRepository asuntoRepository;
    private final EtapaProcesalRepository etapaProcesalRepository;
    private final UsuarioRepository usuarioRepository;

    private final StorageService storageService;
    private final RevisionDocumentoService revisiones;

    @Transactional
    public DocumentoDTO createAndUploadDocument(Long asuntoId, Long etapaId, MultipartFile archivo, String descripcion) {

        Asunto asunto = asuntoRepository.findById(asuntoId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asunto no encontrado"));
        EtapaProcesal etapa = etapaProcesalRepository.findById(etapaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Etapa no encontrada"));
        if (!etapa.getTipoAsunto().getId().equals(asunto.getTipoAsunto().getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Etapa incompatible con el asunto");
        }
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        Usuario autor = usuarioRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Usuario no disponible"));

        Documento documento = Documento.builder()
                .descripcion(descripcion)
                .asunto(asunto)
                .etapaVinculada(etapa)
                .creadoPor(autor)
                .build();
        guardarArchivo(documento, archivo);
        documentoRepository.saveAndFlush(documento);
        revisiones.registrarAlta(documento, autor);
        return mapToDTO(documento);
    }

    @Transactional
    public DocumentoDTO subirCorreccion(Long id, MultipartFile archivo, String observaciones) {
        Documento documento = documentoRepository.buscarParaRevision(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Documento no encontrado"));
        if (documento.getEstadoRevision() != EstadoDoc.CORRECCION) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El documento no está en corrección");
        }
        guardarArchivo(documento, archivo);
        revisiones.cambiarEstado(id, EstadoDoc.EN_REVISION, observaciones);
        return mapToDTO(documento);
    }

    private void guardarArchivo(Documento documento, MultipartFile archivo) {
        if (archivo.isEmpty() || archivo.getOriginalFilename() == null || archivo.getOriginalFilename().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Se requiere un archivo con nombre y contenido");
        }
        String ruta = storageService.uploadFile(archivo, documento.getAsunto().getId());
        // También compensa si el fallo ocurre al confirmar la transacción, después del flush.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        storageService.deleteFile(ruta);
                    } catch (RuntimeException error) {
                        log.error("No se pudo eliminar el archivo sin documento {}", ruta, error);
                    }
                }
            }
        });
        documento.setNombre(archivo.getOriginalFilename());
        documento.setTipoMime(archivo.getContentType());
        documento.setTamano(archivo.getSize());
        documento.setRutaArchivo(ruta);
    }

    public List<DocumentoDTO> getAll() {
        List<Documento> documentos = documentoRepository.findAll();
        return documentos.stream()
                .map(this::mapToDTO)
                .toList();
    }

    public DocumentoDTO getById(Long id) {
        Documento doc = documentoRepository.findById(id).orElseThrow();
        return mapToDTO(doc);
    }

    private DocumentoDTO mapToDTO(Documento doc) {
        return DocumentoDTO.builder()
                .id(doc.getId())
                .nombre(doc.getNombre())
                .descripcion(doc.getDescripcion())
                .rutaArchivo(doc.getRutaArchivo()) 
                .estadoRevision(doc.getEstadoRevision())
                .fechaSubida(doc.getFechaSubida())
                .asuntoId(doc.getAsunto().getId())
                .nombreCreador(doc.getCreadoPor() != null ? doc.getCreadoPor().getEmail() : "Sistema")
                .build();
    }

    public String getDownloadUrl(Long id){
        Documento document = documentoRepository.findById(id)
                    .orElseThrow(()-> new RuntimeException("Documento no encontrado"));
        
        return storageService.generateTemporaryDownloadUrl(document.getRutaArchivo());
    }
}
