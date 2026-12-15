package com.lexflow.api.repository;

import com.lexflow.api.dto.HistorialDocumentoDTO;
import com.lexflow.api.model.HistorialEstadoDocumento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface HistorialEstadoDocumentoRepository extends JpaRepository<HistorialEstadoDocumento, Long> {
    @Query("select h.urlArchivoSnapshot from HistorialEstadoDocumento h where h.documento.id = :doc and h.id = :evento")
    java.util.Optional<String> rutaDeVersion(@Param("doc") Long doc, @Param("evento") Long evento);

    @Query("select distinct h.urlArchivoSnapshot from HistorialEstadoDocumento h where h.documento.id = :doc and h.urlArchivoSnapshot is not null")
    List<String> rutasDeVersiones(@Param("doc") Long doc);

    @Query("""
            select new com.lexflow.api.dto.HistorialDocumentoDTO(
                h.id, h.estadoNuevo, h.observaciones, coalesce(u.nombre, 'Usuario eliminado'), h.fechaCambio)
            from HistorialEstadoDocumento h left join h.usuario u
            where h.documento.id = :id
            order by h.fechaCambio asc, h.id asc
            """)
    List<HistorialDocumentoDTO> listarPorDocumento(@Param("id") Long id);
}
