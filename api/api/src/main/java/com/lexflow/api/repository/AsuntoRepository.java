package com.lexflow.api.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.lexflow.api.model.Asunto;

@Repository
public interface AsuntoRepository extends JpaRepository<Asunto, Long> {
    // Los expedientes anteriores al campo estado se consideran activos también en el DTO.
    @Query("select count(a) from Asunto a where coalesce(a.estado, 'ACTIVO') <> ?1")
    long countByEstadoNot(String estado);
}
