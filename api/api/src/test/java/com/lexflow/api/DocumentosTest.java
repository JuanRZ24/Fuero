package com.lexflow.api;

import com.lexflow.api.dto.CampoPlantillaDTO;
import com.lexflow.api.dto.DocumentoDTO;
import com.lexflow.api.dto.PlantillaDTO;
import com.lexflow.api.model.*;
import com.lexflow.api.repository.DespachoRepository;
import com.lexflow.api.security.TenantContext;
import com.lexflow.api.service.DocumentoService;
import com.lexflow.api.service.PlantillaService;
import com.lexflow.api.service.StorageService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@TestPropertySource(locations = "classpath:arranque.properties", properties =
        "spring.datasource.url=jdbc:h2:mem:documentos;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
@Transactional
class DocumentosTest {
    @Autowired EntityManager em;
    @Autowired DespachoRepository despachos;
    @Autowired PlantillaService plantillas;
    @Autowired DocumentoService documentos;
    @MockitoBean StorageService almacenamiento;

    // Hibernate resuelve el despacho cuando abre la sesión de la prueba.
    @BeforeTransaction
    void crearDespacho() {
        Despacho despacho = despachos.saveAndFlush(Despacho.builder().nombre("Prueba documental").build());
        TenantContext.setCurrentTenant(despacho.getId());
    }

    @AfterTransaction
    void limpiarDespacho() {
        Long id = TenantContext.getCurrentTenant();
        TenantContext.clear();
        despachos.deleteById(id);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void creaListaYRecuperaPlantillaConCampos(boolean requerido) {
        CampoPlantillaDTO monto = CampoPlantillaDTO.builder().nombreLabel("Monto demandado")
                .nombreKey("monto").tipo(TipoCampo.NUMERO).requerido(requerido).build();
        PlantillaDTO creada = plantillas.createPlantilla(PlantillaDTO.builder()
                .nombre("Demanda").descripcion("Cobro de deuda").campos(List.of(monto)).build());
        em.flush();
        em.clear();

        assertTrue(plantillas.getPlantillasByDespacho().stream()
                .anyMatch(p -> creada.getId().equals(p.getId()) && "Demanda".equals(p.getNombre())));
        PlantillaDTO detalle = plantillas.getById(creada.getId());
        assertEquals("Cobro de deuda", detalle.getDescripcion());
        assertEquals(1, detalle.getCampos().size());
        CampoPlantillaDTO campo = detalle.getCampos().getFirst();
        assertEquals("Monto demandado", campo.getNombreLabel());
        assertEquals("monto", campo.getNombreKey());
        assertEquals(TipoCampo.NUMERO, campo.getTipo());
        assertEquals(requerido, em.find(CampoPlantilla.class, campo.getId()).isRequerido());
        assertEquals(requerido, campo.isRequerido());
    }

    @Test
    void plantillaSinCamposSeRecuperaConListaVacia() {
        Long id = plantillas.createPlantilla(PlantillaDTO.builder().nombre("Carátula").build()).getId();
        em.flush();
        em.clear();
        assertTrue(plantillas.getById(id).getCampos().isEmpty());
    }

    @Test
    void documentoNuevoQuedaPendienteYUsaSuRutaParaLaDescarga() {
        Cliente cliente = Cliente.builder().nombre("Cliente").email("cliente@example.test").build();
        Usuario autor = Usuario.builder().nombre("Autora").email("autora@example.test")
                .rol(RolUsuario.PROYECTISTA).passwordHash("prueba").build();
        em.persist(cliente);
        em.persist(autor);
        TipoAsunto tipo = em.createQuery("select t from TipoAsunto t order by t.id", TipoAsunto.class)
                .setMaxResults(1).getSingleResult();
        Asunto asunto = Asunto.builder().cliente(cliente).tipoAsunto(tipo).build();
        em.persist(asunto);
        String ruta = "asuntos/" + asunto.getId() + "/demanda.pdf";
        Documento documento = Documento.builder().asunto(asunto).creadoPor(autor)
                .nombre("demanda.pdf").rutaArchivo(ruta).build();
        em.persist(documento);
        em.flush();
        em.clear();

        DocumentoDTO detalle = documentos.getById(documento.getId());
        assertEquals(EstadoDoc.PENDIENTE, detalle.getEstadoRevision());
        assertNotNull(detalle.getFechaSubida());
        assertEquals(asunto.getId(), detalle.getAsuntoId());
        assertEquals(autor.getEmail(), detalle.getNombreCreador());
        assertTrue(documentos.getAll().stream().anyMatch(d -> documento.getId().equals(d.getId())));

        when(almacenamiento.generateTemporaryDownloadUrl(ruta)).thenReturn("https://example.test/temporal");
        assertEquals("https://example.test/temporal", documentos.getDownloadUrl(documento.getId()));
        verify(almacenamiento).generateTemporaryDownloadUrl(ruta);
    }

    @Test
    void documentoInexistenteNoSolicitaDescarga() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> documentos.getDownloadUrl(-1L));
        assertEquals("Documento no encontrado", error.getMessage());
        verifyNoInteractions(almacenamiento);
    }
}
