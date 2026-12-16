package com.lexflow.api.security;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
// Sin esta anotación las expresiones @PreAuthorize de los controladores no se aplican.
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;

    // Los orígenes salen de la configuración: en producción es el mismo origen HTTPS público que
    // usa la facturación (BILLING_ORIGIN). Con allowCredentials(true), «*» no es una opción.
    @Value("${fuero.cors.origins}")
    private List<String> origenesPermitidos;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // ¡ESTA ES LA LLAVE MÁGICA PARA REACT!
            .cors(cors -> cors.configurationSource(corsConfigurationSource())) 
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/auth/**").permitAll() 
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                // La documentación deja de ser pública: era el mapa completo de la API, suscripción
                // incluida. Además se apaga por configuración salvo en desarrollo (springdoc.*.enabled).
                .requestMatchers(HttpMethod.POST, "/api/suscripcion/webhook").permitAll()
                .requestMatchers("/api/suscripcion", "/api/suscripcion/**").hasAuthority("ADMINISTRADOR")
                // El alta, la edición y la baja de usuarios cambian roles y asientos: solo el administrador.
                .requestMatchers(HttpMethod.POST, "/api/usuarios", "/api/usuarios/**").hasAuthority("ADMINISTRADOR")
                .requestMatchers(HttpMethod.PUT, "/api/usuarios", "/api/usuarios/**").hasAuthority("ADMINISTRADOR")
                .requestMatchers(HttpMethod.DELETE, "/api/usuarios", "/api/usuarios/**").hasAuthority("ADMINISTRADOR")
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    // ¡AQUÍ ESTÁ LA LISTA VIP DE PUERTOS PERMITIDOS!
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        if (origenesPermitidos.stream().anyMatch(o -> o.contains("*")))
            throw new IllegalStateException("fuero.cors.origins no admite comodines: las peticiones "
                    + "llevan credenciales y un origen abierto deja entrar a cualquier sitio.");
        configuration.setAllowedOrigins(origenesPermitidos.stream().map(String::strip).toList());
        
        // Métodos permitidos
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        
        // Cabeceras permitidas
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // Le aplicamos estas reglas a todos tus endpoints (/api/asuntos, /api/clientes, etc)
        source.registerCorsConfiguration("/**", configuration); 
        return source;
    }
}
