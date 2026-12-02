package com.dolcegelato.backend.dto;

import com.dolcegelato.backend.model.MetodoPago;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.math.BigDecimal;

@Getter @Setter
@NoArgsConstructor
// "Cobrar y entregar" en recojo: cómo pagó el cliente en caja
public class PagoRequest {

    @NotNull(message = "El método de pago es obligatorio (EFECTIVO, YAPE, PLIN o TARJETA)")
    private MetodoPago metodoPago;

    // Solo efectivo: con cuánto pagó (para calcular el vuelto). Opcional
    @DecimalMin(value = "0.00", message = "El monto con el que paga no puede ser negativo")
    private BigDecimal pagaCon;
}