package com.lexflow.api.service;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.lexflow.api.repository.ClienteRepository;
import com.lexflow.api.security.TenantContext;
import com.lexflow.api.model.Cliente;


import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

@Service
public class ClienteService {
    

    private final ClienteRepository clienteRepository;

    public ClienteService (ClienteRepository clienteRepository){
        this.clienteRepository = clienteRepository;
    }



    public List<Cliente> getAll(){
        return clienteRepository.findAll();
    }

    public Optional <Cliente> getById(Long id){
        return clienteRepository.findById(id);
    }

    @Transactional
    public Cliente save(Cliente cliente){
        validarDatos(cliente.getNombre(), cliente.getEmail());
        cliente.setDespachoId(TenantContext.getCurrentTenant());
        return guardarCliente(cliente);
    }

    @Transactional
    public Optional<Cliente> update(Long id, Cliente cambios) {
        return clienteRepository.findById(id).map(cliente -> {
            String nombre = cambios.getNombre() != null ? cambios.getNombre() : cliente.getNombre();
            String email = cambios.getEmail() != null ? cambios.getEmail() : cliente.getEmail();
            validarDatos(nombre, email);
            cliente.setNombre(nombre);
            cliente.setEmail(email);
            if (cambios.getTelefono() != null) {
                cliente.setTelefono(cambios.getTelefono());
            }
            return guardarCliente(cliente);
        });
    }

    private void validarDatos(String nombre, String email) {
        if (nombre == null || nombre.isBlank() || email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nombre y correo son obligatorios");
        }
    }

    private Cliente guardarCliente(Cliente cliente) {
        try {
            // Validar la unicidad en la base dentro de la misma transacción.
            return clienteRepository.saveAndFlush(cliente);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "El correo ya está registrado", ex);
            }
            throw ex;
        }
    }

    public boolean delete(Long id){
        clienteRepository.deleteById(id);
        return true;
    }


}
