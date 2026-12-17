package com.lexflow.api.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.lexflow.api.dto.DespachoDTO;
import com.lexflow.api.model.Despacho;
import com.lexflow.api.repository.DespachoRepository;
import com.lexflow.api.security.TenantContext;

import lombok.Data;
import java.util.List;
import java.util.Optional;

/**
 * Despacho es la raíz del tenant, así que no lleva @TenantId y Hibernate no lo filtra solo:
 * cada lectura comprueba a mano que el identificador sea el del token.
 */
@Service
@Data
public class DespachoService {


    private final DespachoRepository despachoRepository;


    /** El despacho del token, nunca la cartera completa de la plataforma. */
    public List<DespachoDTO> getPropio(){
        return getDespacho(despachoDelToken()).map(List::of).orElseGet(List::of);
    }

    public Optional<DespachoDTO> getDespacho(Long id){
        if (id == null || !id.equals(despachoDelToken()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "El despacho no es el del token.");
        return despachoRepository.findById(id).map(DespachoService::aDTO);
    }

    public Despacho saveDespacho(Despacho despacho){
        return despachoRepository.save(despacho);
    }

    private Long despachoDelToken(){
        Long id = TenantContext.getCurrentTenant();
        if (id == null || id <= 0)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La petición no identifica un despacho.");
        return id;
    }

    private static DespachoDTO aDTO(Despacho despacho){
        return DespachoDTO.builder().id(despacho.getId()).nombre(despacho.getNombre())
                .rfc(despacho.getRfc()).tipoPlan(despacho.getTipoPlan())
                .fechaVencimientoPlan(despacho.getFechaVencimientoPlan()).activo(despacho.getActivo()).build();
    }

}
