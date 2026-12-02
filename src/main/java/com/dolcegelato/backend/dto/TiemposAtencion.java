package com.dolcegelato.backend.dto;

import lombok.*;

// Promedios en minutos, medidos con el historial de estados (null = sin datos en el rango)
@Getter
@AllArgsConstructor
public class TiemposAtencion {
    private Integer hastaListo;        // desde que entra el pedido hasta que está listo
    private Integer cocina;            // desde que pasa a preparación hasta que la cocina termina
    private Integer reparto;           // desde que sale el repartidor hasta que se entrega
    private int pedidosMedidos;        // pedidos que llegaron a LISTO en el rango
}
