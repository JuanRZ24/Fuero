package com.lexflow.api.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.lexflow.api.model.Usuario;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Date;

@Service
public class JwtService {

    // Instanciamos el algoritmo una sola vez para reusarlo
    private final Algorithm algorithm;
    
    public JwtService(@Value("${jwt.secret}") String secretKey){
        this.algorithm = Algorithm.HMAC256(secretKey);
    }


    public String generarToken(Usuario usuario) {
        // 1. Iniciamos la construcción del token
        var jwtBuilder = JWT.create()
                .withSubject(usuario.getEmail()) 
                .withClaim("rol", usuario.getRol().name()) 
                .withIssuedAt(new Date()) 
                .withExpiresAt(new Date(System.currentTimeMillis() + 1000 * 60 * 60 * 24));
        
        // 2. Inyectamos el despachoId de forma dinámica
        if (usuario.getDespacho() != null) {
            jwtBuilder.withClaim("despachoId", usuario.getDespacho().getId());
        }

        // 3. Firmamos y cerramos el token
        return jwtBuilder.sign(algorithm); 
    }

    /**
     * Comprueba la firma y la caducidad. Propaga las excepciones de com.auth0 (TokenExpiredException,
     * SignatureVerificationException…) para que el filtro pueda distinguir el motivo: antes se
     * devolvía null y la petición seguía como anónima, así que el cliente recibía un 403 genérico.
     */
    public DecodedJWT verificar(String token) {
        JWTVerifier verifier = JWT.require(algorithm).build();
        return verifier.verify(token);
    }

    // Método para leer el token y sacar el correo
    public String extraerEmail(String token) {
        return verificar(token).getSubject();
    }

    
    public Long extraerDespachoId(String token) {
        // Si el claim no existe o es nulo, asLong() devuelve null.
        return verificar(token).getClaim("despachoId").asLong();
    }
}