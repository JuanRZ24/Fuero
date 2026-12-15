package com.lexflow.api;

import com.lexflow.api.dto.AsuntoDTO;
import com.lexflow.api.dto.MovimientoProcesalDTO;
import com.lexflow.api.dto.TareaRequestDTO;
import com.lexflow.api.dto.VencimientoDTO;
import com.lexflow.api.model.Asunto;
import com.lexflow.api.model.Cliente;
import com.lexflow.api.model.EtapaProcesal;
import com.lexflow.api.model.TipoAsunto;
import com.lexflow.api.model.Despacho;
import com.lexflow.api.model.EstadoTarea;
import com.lexflow.api.model.RolUsuario;
import com.lexflow.api.model.Usuario;
import com.lexflow.api.repository.ClienteRepository;
import com.lexflow.api.repository.DespachoRepository;
import com.lexflow.api.repository.EtapaProcesalRepository;
import com.lexflow.api.repository.TipoAsuntoRepository;
import com.lexflow.api.repository.UsuarioRepository;
import com.lexflow.api.security.TenantContext;
import com.lexflow.api.service.AsuntoService;
import com.lexflow.api.service.MovimientoProcesalService;
import com.lexflow.api.service.TareaService;
import com.lexflow.api.service.VencimientoService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@TestPropertySource("classpath:arranque.properties")
@Transactional
class ExpedientesTest {
    @Autowired DespachoRepository despachos;
    @Autowired ClienteRepository clientes;
    @Autowired UsuarioRepository usuarios;
    @Autowired TipoAsuntoRepository tipos;
    @Autowired EtapaProcesalRepository etapas;
    @Autowired AsuntoService asuntos;
    @Autowired MovimientoProcesalService movimientos;
    @Autowired TareaService tareas;
    @Autowired VencimientoService vencimientos;
    @Autowired EntityManager em;

    private Long despachoId;
    private Usuario autora;
    private Usuario proyectista;
    private AsuntoDTO asunto;

    // Hibernate resuelve el despacho al abrir la sesión de la transacción.
    @BeforeTransaction
    void prepararDespacho() {
        despachoId = despachos.save(Despacho.builder().nombre("Despacho de prueba").build()).getId();
        TenantContext.setCurrentTenant(despachoId);
    }

    @AfterTransaction
    void limpiarDespacho() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
        despachos.deleteById(despachoId);
    }

    @BeforeEach
    void abrirExpediente() {
        autora = crearUsuario("Ana", RolUsuario.COORDINADOR);
        proyectista = crearUsuario("Luis", RolUsuario.PROYECTISTA);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(autora.getEmail(), null));
        var cliente = clientes.save(Cliente.builder().nombre("Cliente de prueba").email("cliente@example.test").build());
        var tipo = tipos.findAll().getFirst();
        var etapa = etapas.findByTipoAsuntoIdOrderByOrdenAsc(tipo.getId()).getFirst();
        asunto = asuntos.save(AsuntoDTO.builder().clienteId(cliente.getId()).tipoAsuntoId(tipo.getId())
                .etapaProcesalId(etapa.getId()).actoImpugnar("Multa").build());
    }

    private Usuario crearUsuario(String nombre, RolUsuario rol) {
        return usuarios.save(Usuario.builder().nombre(nombre).email(nombre + "@example.test")
                .passwordHash("prueba").rol(rol).build());
    }

    private void recargarDesdeBase() {
        em.flush();
        em.clear();
    }

    @Test
    void actualizaElActoSinPerderClienteTipoNiEtapa() {
        asuntos.update(asunto.getId(), AsuntoDTO.builder().actoImpugnar("Multa municipal").build());
        recargarDesdeBase();
        var actualizado = asuntos.getById(asunto.getId());
        assertThat(actualizado.getActoImpugnar()).isEqualTo("Multa municipal");
        assertThat(actualizado.getCliente().getNombre()).isEqualTo("Cliente de prueba");
        assertThat(actualizado.getTipoAsunto().getId()).isEqualTo(asunto.getTipoAsunto().getId());
        assertThat(actualizado.getEtapaActual().getNombre()).isEqualTo("Demanda");
    }

    @Test
    void iniciaActivoYPermiteCerrarYReabrir() {
        recargarDesdeBase();
        assertThat(asuntos.getById(asunto.getId()).getEstado()).isEqualTo("ACTIVO");
        asuntos.update(asunto.getId(), AsuntoDTO.builder().estado("CERRADO").build());
        recargarDesdeBase();
        assertThat(asuntos.getById(asunto.getId()).getEstado()).isEqualTo("CERRADO");
        asuntos.update(asunto.getId(), AsuntoDTO.builder().estado("ACTIVO").build());
        recargarDesdeBase();
        assertThat(asuntos.getById(asunto.getId()).getEstado()).isEqualTo("ACTIVO");
    }

    @Test
    void leeExpedientesAnterioresSinEstadoComoActivos() {
        em.find(Asunto.class, asunto.getId()).setEstado(null);
        recargarDesdeBase();
        assertThat(asuntos.getById(asunto.getId()).getEstado()).isEqualTo("ACTIVO");
    }

    @Test
    void rechazaEstadosDesconocidos() {
        assertThatThrownBy(() -> asuntos.update(asunto.getId(), AsuntoDTO.builder().estado("OTRO").build()))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    @Test
    void conservaCamposNoEnviadosYPermiteBorrarDeFormaExplicita() {
        var inicial = asuntos.save(AsuntoDTO.builder().clienteId(asunto.getCliente().getId())
                .tipoAsuntoId(asunto.getTipoAsunto().getId()).etapaProcesalId(asunto.getEtapaProcesalId())
                .descripcion("Inicial").camposDinamicos(Map.of("sala", "A", "folio", "123")).build());
        recargarDesdeBase();
        asuntos.update(inicial.getId(), AsuntoDTO.builder().camposDinamicos(Map.of("sala", "B")).build());
        recargarDesdeBase();
        var editado = asuntos.getById(inicial.getId());
        assertThat(editado.getDescripcion()).isEqualTo("Inicial");
        assertThat(editado.getCamposDinamicos()).isEqualTo(Map.of("sala", "B", "folio", "123"));
        asuntos.update(inicial.getId(), AsuntoDTO.builder().descripcion("Revisado").build());
        recargarDesdeBase();
        assertThat(asuntos.getById(inicial.getId()).getDescripcion()).isEqualTo("Revisado");
        asuntos.update(inicial.getId(), AsuntoDTO.builder().descripcion("")
                .camposDinamicos(Collections.singletonMap("sala", null)).build());
        recargarDesdeBase();
        var finalizado = asuntos.getById(inicial.getId());
        assertThat(finalizado.getDescripcion()).isNull();
        assertThat(finalizado.getCamposDinamicos()).isEqualTo(Map.of("folio", "123"));
    }

    @Test
    void rechazaLaClaveInternaDeDescripcion() {
        var dto = AsuntoDTO.builder().camposDinamicos(Map.of("_fuero_descripcion", "Otra")).build();
        assertThatThrownBy(() -> asuntos.update(asunto.getId(), dto))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    @Test
    void cambiaEtapaYPermiteCambiarTipoConSuNuevaEtapa() {
        var siguiente = etapas.findByTipoAsuntoIdOrderByOrdenAsc(asunto.getTipoAsunto().getId()).get(1);
        asuntos.update(asunto.getId(), AsuntoDTO.builder().etapaProcesalId(siguiente.getId()).build());
        recargarDesdeBase();
        assertThat(asuntos.getById(asunto.getId()).getEtapaProcesalId()).isEqualTo(siguiente.getId());
        var tipo = tipos.save(TipoAsunto.builder().nombre("Otro juicio").build());
        var etapa = etapas.save(EtapaProcesal.builder().tipoAsunto(tipo).nombre("Inicio")
                .orden(1).esEtapaFinal(false).build());
        asuntos.update(asunto.getId(), AsuntoDTO.builder().tipoAsuntoId(tipo.getId())
                .etapaProcesalId(etapa.getId()).build());
        recargarDesdeBase();
        var editado = asuntos.getById(asunto.getId());
        assertThat(editado.getTipoAsunto().getId()).isEqualTo(tipo.getId());
        assertThat(editado.getEtapaProcesalId()).isEqualTo(etapa.getId());
    }

    @Test
    void rechazaCambioDeTipoQueDejaUnaEtapaIncompatible() {
        var tipo = tipos.save(TipoAsunto.builder().nombre("Otro juicio").build());
        var dto = AsuntoDTO.builder().tipoAsuntoId(tipo.getId()).build();
        assertThatThrownBy(() -> asuntos.update(asunto.getId(), dto))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400");
    }

    @Test
    void rechazaAsuntosSinCliente() {
        assertThatThrownBy(() -> asuntos.save(new AsuntoDTO()))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("clienteId");
    }

    @Test
    void agregarDosVecesAlMismoParticipanteNoDuplicaElEquipo() {
        asuntos.addParticipant(asunto.getId(), proyectista.getId());
        asuntos.addParticipant(asunto.getId(), proyectista.getId());
        recargarDesdeBase();
        assertThat(asuntos.getLegalTeam(asunto.getId())).extracting(Usuario::getId)
                .containsExactly(proyectista.getId());
    }

    @Test
    void elHistorialConservaAutorFechaYVencimientoDelMovimiento() {
        var limite = LocalDate.now().plusDays(5);
        movimientos.createMovement(MovimientoProcesalDTO.builder().asuntoId(asunto.getId())
                .titulo("Notificación").descripcion("Recepción de oficio").fechaVencimiento(limite).build(),
                autora.getEmail());
        recargarDesdeBase();
        assertThat(movimientos.getHistory(asunto.getId())).singleElement().satisfies(m -> {
            assertThat(m.getTitulo()).isEqualTo("Notificación");
            assertThat(m.getNombreCreador()).isEqualTo(autora.getEmail());
            assertThat(m.getFechaMovimiento()).isNotNull();
            assertThat(m.getFechaVencimiento()).isEqualTo(limite);
        });
    }

    @Test
    void laTareaNacePendienteConCreadorYAsignadoDistintos() {
        var solicitud = new TareaRequestDTO();
        solicitud.setAsuntoId(asunto.getId());
        solicitud.setTitulo("Revisar anexos");
        solicitud.setUsuarioAsignadoId(proyectista.getId());
        solicitud.setFechaLimite(LocalDate.now().plusDays(2));
        var id = tareas.createTarea(solicitud).getId();
        recargarDesdeBase();
        var tarea = tareas.getTarea(id).orElseThrow();
        assertThat(tarea.getAsunto().getId()).isEqualTo(asunto.getId());
        assertThat(tarea.getEstado()).isEqualTo(EstadoTarea.PENDIENTE);
        assertThat(tarea.getUsuarioCreador().getId()).isEqualTo(autora.getId());
        assertThat(tarea.getUsuarioAsignado().getId()).isEqualTo(proyectista.getId());
        assertThat(tarea.getFechaVencimiento()).isEqualTo(solicitud.getFechaLimite());
    }

    @Test
    void elPanelOrdenaPorFechaYCompletarUnPlazoConservaElHistorial() {
        var hoy = LocalDate.now();
        var posterior = crearPlazo(hoy.plusDays(7), null);
        var urgente = crearPlazo(hoy.plusDays(1), asunto.getEtapaProcesalId());
        recargarDesdeBase();
        assertThat(vencimientos.getPendingDashboard()).extracting(VencimientoDTO.Response::getId)
                .containsExactly(urgente, posterior);
        vencimientos.markAsCompleted(urgente);
        recargarDesdeBase();
        assertThat(vencimientos.getPendingDashboard()).extracting(VencimientoDTO.Response::getId)
                .containsExactly(posterior);
        var historial = vencimientos.getByAsunto(asunto.getId());
        assertThat(historial).extracting(VencimientoDTO.Response::getEtapaNombre).containsExactly("Demanda", "General");
        assertThat(historial).extracting(VencimientoDTO.Response::isCompletado).containsExactly(true, false);
    }

    private Long crearPlazo(LocalDate fecha, Long etapaId) {
        var solicitud = new VencimientoDTO.Request();
        solicitud.setAsuntoId(asunto.getId());
        solicitud.setEtapaId(etapaId);
        solicitud.setFechaLimite(fecha);
        solicitud.setDescripcion("Entrega de pruebas");
        return vencimientos.create(solicitud).getId();
    }
}
