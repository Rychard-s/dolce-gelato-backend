package com.dolcegelato.backend.dto;

import lombok.*;

import java.math.BigDecimal;

// Total calculado por el servidor ANTES de confirmar (para mostrarlo y para cobrar en línea)
@Getter
@AllArgsConstructor
public class CotizacionResponse {
    private BigDecimal subtotal;
    private BigDecimal descuento;
    private BigDecimal costoEnvio;
    private BigDecimal total;
    private String promocion;       // título de la promoción aplicada (null si no hay)
    private Integer minutosEstimados;
}
