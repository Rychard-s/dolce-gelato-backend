package com.dolcegelato.backend.config;

import com.dolcegelato.backend.model.Rol;
import com.dolcegelato.backend.model.Usuario;
import com.dolcegelato.backend.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

// Al arrancar crea las cuentas de prueba que falten (no toca las que ya existen).
// Cuentas según cómo trabaja el local: el dueño, una cuenta de atención por turno, el cocinero y el motorizado
// @Order(2): corre después de ActualizadorEsquema
@Component
@Order(2)
@RequiredArgsConstructor
public class InicializadorUsuarios implements CommandLineRunner {

    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        crearSiFalta("admin", "Administrador", "admin123", Rol.ADMIN, null);
        crearSiFalta("atencion.manana", "Atención - turno mañana", "atencion123", Rol.ATENCION, null);
        crearSiFalta("atencion.tarde", "Atención - turno tarde", "atencion123", Rol.ATENCION, null);
        crearSiFalta("cocina", "Cocina", "cocina123", Rol.COCINA, null);
        // Una cuenta para el celular del motorizado
        crearSiFalta("reparto", "Reparto (motorizado)", "reparto123", Rol.REPARTIDOR, null);
        // Cliente de prueba: ingresa con su celular
        crearSiFalta("912345678", "Cliente de prueba", "cliente123", Rol.CLIENTE, "912345678");
    }

    private void crearSiFalta(String username, String nombre, String password, Rol rol, String telefono) {
        if (usuarioRepository.existsByUsernameIgnoreCase(username)) {
            return;
        }
        Usuario usuario = new Usuario();
        usuario.setUsername(username);
        usuario.setNombre(nombre);
        usuario.setPasswordHash(passwordEncoder.encode(password));
        usuario.setRol(rol);
        usuario.setActivo(true);
        usuario.setTelefono(telefono);
        usuarioRepository.save(usuario);
        System.out.println(">>> Usuario de prueba creado: " + username + " / " + password + " (" + rol + ")");
    }
}
