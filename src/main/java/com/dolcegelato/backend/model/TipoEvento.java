package com.dolcegelato.backend.model;

// Qué se registró en el historial del pedido
public enum TipoEvento {
    CREADO,         // el pedido entra al sistema (web o mostrador)
    CAMBIO_ESTADO,  // pasó de un estado a otro
    COCINA_LISTA,   // la cocina terminó su parte (hamburguesas, sándwiches, piqueos)
    PAGO            // se registró el pago (en el local, al repartidor o en línea)
}
