package com.lexflow.api.dto;

import com.lexflow.api.model.EstadoDoc;

import java.time.LocalDateTime;

public record HistorialDocumentoDTO(
        Long id,
        EstadoDoc estadoNuevo,
        String observaciones,
        String nombreUsuario,
        LocalDateTime fechaCambio
) {}
