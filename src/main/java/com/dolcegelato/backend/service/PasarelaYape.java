package com.dolcegelato.backend.service;

import java.math.BigDecimal;

// Cobro con Yape desde la web, como lo hacen las pasarelas peruanas (Culqi, Niubiz, Mercado Pago):
// el cliente escribe el celular de su Yape y el "código de aprobación" de 6 dígitos que le da la app.
// El resto del sistema solo conoce esta interfaz. Hoy la implementa SimuladorYape (modo prueba);
// cuando el negocio active una pasarela con su RUC, se agrega otra implementación y nada más cambia.
public interface PasarelaYape {

    // Cobra el monto y devuelve el número de operación. Si la pasarela rechaza, lanza ReglaNegocioException
    String cobrar(BigDecimal monto, String celular, String codigoAprobacion, String descripcion);

    // Para mostrarlo en el historial (ej. "Yape (simulado)")
    String nombre();
}
