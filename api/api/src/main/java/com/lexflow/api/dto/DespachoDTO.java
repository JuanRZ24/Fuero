package com.lexflow.api.dto;

import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Data;

/**
 * Vista del despacho propio. Deja fuera carpetaDriveId y los campos comerciales internos
 * (límite de usuarios gratis y precio por usuario extra), que no le sirven al frontend.
 */
@Data
@Builder
public class DespachoDTO {
    private Long id;
    private String nombre;
    private String rfc;
    private String tipoPlan;
    private LocalDateTime fechaVencimientoPlan;
    private Boolean activo;
}
