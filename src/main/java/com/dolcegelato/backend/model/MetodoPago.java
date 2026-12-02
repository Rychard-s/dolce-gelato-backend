package com.dolcegelato.backend.model;

// RN-11: cómo pagó el cliente. Si pagó con Yape desde la web (pasarela), Pedido.pagoEnLinea = true
public enum MetodoPago {
    EFECTIVO,
    YAPE,
    PLIN,
    TARJETA
}
