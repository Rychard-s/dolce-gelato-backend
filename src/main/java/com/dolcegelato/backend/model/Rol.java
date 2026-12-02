package com.dolcegelato.backend.model;

// Roles según cómo trabaja el local:
// ADMIN: el dueño. ATENCION: el mostrador (una cuenta por turno). COCINA: el cocinero de la línea Burger.
// REPARTIDOR: el motorizado (marca que salió, que entregó o que no pudo entregar).
// CLIENTE: se registra desde la web para ver sus pedidos
public enum Rol {
    ADMIN,
    ATENCION,
    COCINA,
    REPARTIDOR,
    CLIENTE
}
