package com.dolcegelato.backend.dto;

import com.dolcegelato.backend.model.Pedido;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

// Lo que el sistema espera encontrar en caja antes de cerrar el turno
@Getter
@AllArgsConstructor
public class ResumenTurno {
    private String cuenta;               // nombre de la cuenta (ej. "Atención - turno mañana")
    private LocalDateTime desde;         // primer cobro sin cerrar (null si no hay cobros)
    private int pedidos;
    private BigDecimal esperadoEfectivo;
    private BigDecimal esperadoYapePlin;
    private BigDecimal esperadoTarjeta;
    private BigDecimal totalEsperado;
    private List<Pedido> porRendir;      // efectivo que el repartidor cobró y aún no entrega a atención
}
