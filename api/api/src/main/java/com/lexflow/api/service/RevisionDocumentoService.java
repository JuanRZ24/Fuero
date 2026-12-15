package com.lexflow.api.service;

import com.lexflow.api.dto.HistorialDocumentoDTO;
import com.lexflow.api.model.Documento;
import com.lexflow.api.model.EstadoDoc;
import com.lexflow.api.model.HistorialEstadoDocumento;
import com.lexflow.api.model.RolUsuario;
import com.lexflow.api.model.Usuario;
import com.lexflow.api.repository.DocumentoRepository;
import com.lexflow.api.repository.HistorialEstadoDocumentoRepository;
import com.lexflow.api.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RevisionDocumentoService {
    private final DocumentoRepository documentos;
    private final HistorialEstadoDocumentoRepository cambios;
    private final UsuarioRepository usuarios;
    private final StorageService almacenamiento;

    @Transactional(readOnly = true)
    public String descargarVersion(Long id, Long evento) {
        if (!documentos.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Documento no encontrado");
        }
        String ruta = cambios.rutaDeVersion(id, evento)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Versión no disponible"));
        return almacenamiento.generateTemporaryDownloadUrl(ruta);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarAlta(Documento doc, Usuario autor) {
        registrar(doc, autor, null);
    }

    @Transactional
    public void cambiarEstado(Long id, EstadoDoc estado, String observaciones) {
        if (estado == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Se requiere el estado");
        }
        Usuario autor = usuarioActual();
        Documento doc = documentos.buscarParaRevision(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Documento no encontrado"));
        EstadoDoc actual = doc.getEstadoRevision();
        if (actual == estado) {
            return;
        }
        if (!permiteCambio(actual, estado)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cambio de estado no permitido");
        }
        if (actual == EstadoDoc.EN_REVISION && autor.getRol() != RolUsuario.ADMINISTRADOR
                && autor.getRol() != RolUsuario.COORDINADOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La decisión requiere un revisor");
        }
        doc.setEstadoRevision(estado);
        registrar(doc, autor, observaciones);
    }

    @Transactional(readOnly = true)
    public List<HistorialDocumentoDTO> historial(Long id) {
        if (!documentos.existsById(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Documento no encontrado");
        }
        return cambios.listarPorDocumento(id);
    }

    private boolean permiteCambio(EstadoDoc actual, EstadoDoc nuevo) {
        return switch (actual) {
            case PENDIENTE, CORRECCION -> nuevo == EstadoDoc.EN_REVISION;
            case EN_REVISION -> nuevo == EstadoDoc.APROBADO || nuevo == EstadoDoc.RECHAZADO
                    || nuevo == EstadoDoc.CORRECCION;
            case RECHAZADO -> nuevo == EstadoDoc.CORRECCION;
            case APROBADO -> false;
            case null -> false;
        };
    }

    private Usuario usuarioActual() {
        var autenticacion = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacion == null || !autenticacion.isAuthenticated()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Se requiere un usuario autenticado");
        }
        return usuarios.findByEmail(autenticacion.getName())
                .filter(Usuario::isEnabled)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Usuario no disponible"));
    }

    private void registrar(Documento doc, Usuario autor, String observaciones) {
        cambios.saveAndFlush(HistorialEstadoDocumento.builder()
                .documento(doc)
                .usuario(autor)
                .estadoNuevo(doc.getEstadoRevision())
                .urlArchivoSnapshot(doc.getRutaArchivo())
                .observaciones(observaciones)
                .build());
    }
}
