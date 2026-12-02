package com.dolcegelato.backend.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

// ddl-auto=update agrega tablas y columnas nuevas, pero NO cambia columnas que ya existen.
// En una base creada con la versión anterior faltan dos ajustes, que se hacen aquí una sola vez:
//  1. usuarios.rol: MySQL la creó como ENUM con los roles de ese momento (sin ATENCION o sin REPARTIDOR).
//     Se pasa a VARCHAR para que acepte roles nuevos
//  2. pedidos.telefono: era obligatorio y en las ventas del mostrador puede quedar vacío
// En una base nueva no hace nada. Corre antes de crear los usuarios de prueba (@Order)
@Component
@Order(1)
public class ActualizadorEsquema implements CommandLineRunner {

    private final DataSource dataSource;

    public ActualizadorEsquema(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(String... args) {
        try (Connection conexion = dataSource.getConnection()) {
            String tipoRol = tipoDeColumna(conexion, "usuarios", "rol");
            if (tipoRol != null && tipoRol.toLowerCase().startsWith("enum") && !tipoRol.contains("REPARTIDOR")) {
                ejecutar(conexion, "ALTER TABLE usuarios MODIFY COLUMN rol VARCHAR(10) NOT NULL");
                System.out.println(">>> Esquema actualizado: usuarios.rol acepta los roles ATENCION y REPARTIDOR");
            }
            if ("NO".equals(aceptaNulos(conexion, "pedidos", "telefono"))) {
                ejecutar(conexion, "ALTER TABLE pedidos MODIFY COLUMN telefono VARCHAR(15) NULL");
                System.out.println(">>> Esquema actualizado: pedidos.telefono es opcional (ventas del mostrador)");
            }
        } catch (SQLException e) {
            System.out.println(">>> No se pudo revisar el esquema: " + e.getMessage()
                    + ". Si hay errores, borra la base dolce_gelato y vuelve a arrancar.");
        }
    }

    private static String tipoDeColumna(Connection conexion, String tabla, String columna) throws SQLException {
        return datoDeColumna(conexion, tabla, columna, "COLUMN_TYPE");
    }

    private static String aceptaNulos(Connection conexion, String tabla, String columna) throws SQLException {
        return datoDeColumna(conexion, tabla, columna, "IS_NULLABLE");
    }

    private static String datoDeColumna(Connection conexion, String tabla, String columna, String dato)
            throws SQLException {
        String sql = "SELECT " + dato + " FROM information_schema.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?";
        try (PreparedStatement consulta = conexion.prepareStatement(sql)) {
            consulta.setString(1, tabla);
            consulta.setString(2, columna);
            try (ResultSet resultado = consulta.executeQuery()) {
                return resultado.next() ? resultado.getString(1) : null;
            }
        }
    }

    private static void ejecutar(Connection conexion, String sql) throws SQLException {
        try (Statement sentencia = conexion.createStatement()) {
            sentencia.execute(sql);
        }
    }
}
