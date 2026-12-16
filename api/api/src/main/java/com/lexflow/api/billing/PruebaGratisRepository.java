package com.lexflow.api.billing;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface PruebaGratisRepository extends JpaRepository<PruebaGratis, Long> {
    Optional<PruebaGratis> findByDespachoId(Long despachoId);

    boolean existsByCorreo(String correo);
}
