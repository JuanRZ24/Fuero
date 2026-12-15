package com.lexflow.api.service;


import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.lexflow.api.dto.AsuntoDTO;
import com.lexflow.api.dto.ClienteDTO;
import com.lexflow.api.dto.EtapaProcesalDTO;
import com.lexflow.api.dto.TipoAsuntoDTO;
import com.lexflow.api.model.Asunto;
import com.lexflow.api.model.AsuntoUsuario;
import com.lexflow.api.model.AsuntoUsuarioId;
import com.lexflow.api.model.Documento;
import com.lexflow.api.model.EtapaProcesal;
import com.lexflow.api.model.TipoAsunto;
import com.lexflow.api.model.Usuario;
import com.lexflow.api.repository.AsuntoRepository;
import com.lexflow.api.repository.AsuntoUsuarioRepository;
import com.lexflow.api.repository.ClienteRepository;
import com.lexflow.api.repository.EtapaProcesalRepository;
import com.lexflow.api.repository.TareaRepository;
import com.lexflow.api.repository.TipoAsuntoRepository;
import com.lexflow.api.repository.UsuarioRepository;
import com.lexflow.api.repository.VencimientoRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;


@Service
@Slf4j
public class AsuntoService {
    // La descripción vive en el JSONB existente y solo se expone como propiedad del DTO.
    private static final String DESCRIPCION = "_fuero_descripcion";
    

    private final EtapaProcesalRepository etapaProcesalRepository;
    private final AsuntoRepository asuntoRepository;
    private final ClienteRepository clienteRepository;
    private final UsuarioRepository usuarioRepository;
    private final TipoAsuntoRepository tipoAsuntoRepository;
    private final AsuntoUsuarioRepository asuntoUsuarioRepository;
    private final VencimientoRepository vencimientoRepository;
    private final TareaRepository tareaRepository;
    private final StorageService storageService;

    public AsuntoService (AsuntoRepository asuntoRepository,TareaRepository tareaRepository, ClienteRepository clienteRepository,VencimientoRepository vencimientoRepository, TipoAsuntoRepository tipoAsuntoRepository, UsuarioRepository usuarioRepository, AsuntoUsuarioRepository asuntoUsuarioRepository,StorageService storageService, EtapaProcesalRepository etapaProcesalRepository){
        this.asuntoRepository = asuntoRepository;
        this.clienteRepository = clienteRepository;
        this.usuarioRepository = usuarioRepository;
        this.vencimientoRepository = vencimientoRepository;
        this.tipoAsuntoRepository = tipoAsuntoRepository;
        this.asuntoUsuarioRepository = asuntoUsuarioRepository;
        this.etapaProcesalRepository = etapaProcesalRepository;
        this.tareaRepository = tareaRepository;
        this.storageService = storageService;
    }


    private AsuntoDTO mapToDTO(Asunto asunto) {
        ClienteDTO clienteDTO = null;
        if (asunto.getCliente() != null) {
            clienteDTO = ClienteDTO.builder()
                    .id(asunto.getCliente().getId())
                    .nombre(asunto.getCliente().getNombre())
                    .email(asunto.getCliente().getEmail())
                    .telefono(asunto.getCliente().getTelefono())
                    .build();
        }

        TipoAsuntoDTO typeDTO = null;
        if (asunto.getTipoAsunto() != null) {
            typeDTO = TipoAsuntoDTO.builder()
                    .id(asunto.getTipoAsunto().getId())
                    .nombre(asunto.getTipoAsunto().getNombre())
                    .build();
        }
        EtapaProcesalDTO etapaDTO = null;
        if (asunto.getEtapaActual() != null) {
            etapaDTO = EtapaProcesalDTO.builder()
                    .id(asunto.getEtapaActual().getId())
                    .nombre(asunto.getEtapaActual().getNombre())
                    .build();
        }

        Map<String, Object> campos = copiarCampos(asunto);
        Object descripcion = campos.remove(DESCRIPCION);
        return AsuntoDTO.builder()
                .descripcion(descripcion instanceof String texto ? texto : null)
                .id(asunto.getId())
                .actoImpugnar(asunto.getActoImpugnar())
                .cliente(clienteDTO)
                .tipoAsunto(typeDTO)
                .estado(asunto.getEstado() == null ? Asunto.ACTIVO : asunto.getEstado())
                .etapaActual(etapaDTO)
                .etapaProcesalId(asunto.getEtapaActual() != null ? asunto.getEtapaActual().getId() : null)
                .camposDinamicos(campos)
                .build();
    }


    @Transactional(readOnly = true)
    public List<AsuntoDTO> getAll() {
        return asuntoRepository.findAll().stream()
                .map(this::mapToDTO)
                .toList();
    }

    @Transactional(readOnly = true)
    public AsuntoDTO getById(Long id) {
        Asunto asunto = asuntoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Error: El asunto no existe o no tienes permisos para verlo"));

        return mapToDTO(asunto);
    }

    @Transactional
    public AsuntoDTO save(AsuntoDTO dto) {
        if (dto.getClienteId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El clienteId es obligatorio");
        }
        if (dto.getTipoAsuntoId() == null || dto.getEtapaProcesalId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Se requieren tipoAsuntoId y etapaProcesalId");
        }
        if (dto.getEstado() != null && !Asunto.ACTIVO.equals(dto.getEstado())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Un asunto nuevo debe estar ACTIVO");
        }
        Asunto asunto = Asunto.builder().build();
        aplicarCambios(asunto, dto);
        return mapToDTO(asuntoRepository.save(asunto));
    }

    @Transactional
    public AsuntoDTO update(Long id, AsuntoDTO dto) {
        Asunto asunto = asuntoRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asunto no encontrado"));
        aplicarCambios(asunto, dto);
        return mapToDTO(asuntoRepository.save(asunto));
    }

    private void aplicarCambios(Asunto asunto, AsuntoDTO dto) {
        if (dto.getEstado() != null) {
            if (!Asunto.ACTIVO.equals(dto.getEstado()) && !Asunto.CERRADO.equals(dto.getEstado())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Estado esperado ACTIVO o CERRADO");
            }
            asunto.setEstado(dto.getEstado());
        }
        if (dto.getTipoAsuntoId() != null || dto.getEtapaProcesalId() != null) {
            TipoAsunto tipo = dto.getTipoAsuntoId() == null ? asunto.getTipoAsunto()
                    : tipoAsuntoRepository.findById(dto.getTipoAsuntoId())
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tipo no encontrado"));
            EtapaProcesal etapa = dto.getEtapaProcesalId() == null ? asunto.getEtapaActual()
                    : etapaProcesalRepository.findById(dto.getEtapaProcesalId())
                            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Etapa no encontrada"));
            if (etapa == null || !etapa.getTipoAsunto().getId().equals(tipo.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La etapa no corresponde al tipo de asunto");
            }
            asunto.setTipoAsunto(tipo);
            asunto.setEtapaActual(etapa);
        }
        if (dto.getClienteId() != null) {
            asunto.setCliente(clienteRepository.findById(dto.getClienteId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cliente no encontrado")));
        }
        if (dto.getActoImpugnar() != null) {
            asunto.setActoImpugnar(dto.getActoImpugnar());
        }
        if (dto.getCamposDinamicos() != null || dto.getDescripcion() != null) {
            actualizarCampos(asunto, dto);
        }
    }

    private void actualizarCampos(Asunto asunto, AsuntoDTO dto) {
        Map<String, Object> campos = copiarCampos(asunto);
        if (dto.getCamposDinamicos() != null) {
            if (dto.getCamposDinamicos().containsKey(DESCRIPCION)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Clave reservada " + DESCRIPCION);
            }
            dto.getCamposDinamicos().forEach((clave, valor) -> campos.compute(clave, (k, anterior) -> valor));
        }
        if (dto.getDescripcion() != null) {
            if (dto.getDescripcion().isBlank()) {
                campos.remove(DESCRIPCION);
            } else {
                campos.put(DESCRIPCION, dto.getDescripcion());
            }
        }
        asunto.setCamposDinamicos(campos);
    }

    private Map<String, Object> copiarCampos(Asunto asunto) {
        return asunto.getCamposDinamicos() == null ? new HashMap<>() : new HashMap<>(asunto.getCamposDinamicos());
    }

    @Transactional
    public boolean delete(Long id) {
        Asunto asunto = asuntoRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Asunto no encontrado"));

            if (asunto.getDocumentos() != null && !asunto.getDocumentos().isEmpty()) {
            for (Documento doc : asunto.getDocumentos()) {
                try {
                    storageService.deleteFile(doc.getRutaArchivo());
                } catch (Exception e) {
                    log.error("Fallo al borrar archivo físico huérfano: {}", doc.getRutaArchivo());
                }
            }
        }

        asuntoRepository.delete(asunto);

        return true;
    }

    @Transactional
    public void addParticipant(Long asuntoId, Long usuarioId) {
        Asunto asunto = asuntoRepository.findById(asuntoId)
                .orElseThrow(() -> new RuntimeException("Expediente no encontrado con ID: " + asuntoId));

        Usuario newParticipant = usuarioRepository.findById(usuarioId)
                .orElseThrow(() -> new RuntimeException("Usuario no encontrado con ID: " + usuarioId));

        if (asuntoUsuarioRepository.existsById_AsuntoIdAndId_UsuarioId(asuntoId, usuarioId)) {
            System.out.println("⚠️ El abogado ya estaba asignado a este expediente.");
            return;
        }

        AsuntoUsuarioId compositeId = new AsuntoUsuarioId(asuntoId, usuarioId);

        AsuntoUsuario newRelation = AsuntoUsuario.builder()
                .id(compositeId)
                .asunto(asunto)
                .usuario(newParticipant)
                .esResponsable(false)
                .build();

        asuntoUsuarioRepository.save(newRelation);
        
        System.out.println("✅ Proyectista " + newParticipant.getNombre() + " asignado al expediente " + asunto.getId());
    }

    public List<Usuario> getLegalTeam(Long asuntoId) {
        return asuntoUsuarioRepository.findById_AsuntoId(asuntoId).stream()
                .map(AsuntoUsuario::getUsuario)
                .toList();
    }

}
