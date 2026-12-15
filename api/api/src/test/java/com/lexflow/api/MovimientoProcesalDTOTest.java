package com.lexflow.api;

import com.lexflow.api.dto.MovimientoProcesalDTO;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class MovimientoProcesalDTOTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void admiteMovimientoSinFechas() {
        MovimientoProcesalDTO solicitud = json.readValue("""
                {"asuntoId":7,"titulo":"Acuerdo","descripcion":"Acuerdo recibido"}
                """, MovimientoProcesalDTO.class);

        assertEquals(7L, solicitud.getAsuntoId());
        assertEquals("Acuerdo", solicitud.getTitulo());
        assertEquals("Acuerdo recibido", solicitud.getDescripcion());
        assertNull(solicitud.getFechaMovimiento());
        assertNull(solicitud.getFechaVencimiento());
    }

    @Test
    void conservaFechaLocalYVencimientoEnJson() {
        MovimientoProcesalDTO solicitud = json.readValue("""
                {"asuntoId":7,"titulo":"Oficio","descripcion":"Notificación",
                 "fechaMovimiento":"2026-12-14T13:45:12","fechaVencimiento":"2027-01-20"}
                """, MovimientoProcesalDTO.class);

        assertEquals(LocalDateTime.of(2026, 12, 14, 13, 45, 12), solicitud.getFechaMovimiento());
        assertEquals(LocalDate.of(2027, 1, 20), solicitud.getFechaVencimiento());
        var respuesta = json.readTree(json.writeValueAsString(solicitud));
        assertEquals("2026-12-14T13:45:12", respuesta.get("fechaMovimiento").asString());
        assertEquals("2027-01-20", respuesta.get("fechaVencimiento").asString());
    }
}
