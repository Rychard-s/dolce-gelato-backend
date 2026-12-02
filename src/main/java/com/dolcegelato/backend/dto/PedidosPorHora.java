package com.dolcegelato.backend.dto;

import lombok.*;

// Cuántos pedidos entran en cada hora del día (para decidir cuánto personal poner)
@Getter
@AllArgsConstructor
public class PedidosPorHora {
    private int hora;      // 10 = de 10:00 a 10:59
    private int pedidos;
}
