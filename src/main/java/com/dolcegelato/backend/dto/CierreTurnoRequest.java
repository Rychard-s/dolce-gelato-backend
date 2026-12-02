package com.dolcegelato.backend.dto;

import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;

// Lo que el personal contó al cerrar su turno
@Getter @Setter
@NoArgsConstructor
public class CierreTurnoRequest {

    @NotNull(message = "Indique el efectivo contado (0 si no hay)")
    @DecimalMin(value = "0.00", message = "El efectivo contado no puede ser negativo")
    private BigDecimal contadoEfectivo;

    @NotNull(message = "Indique lo recibido por Yape y Plin (0 si no hay)")
    @DecimalMin(value = "0.00", message = "El monto de Yape y Plin no puede ser negativo")
    private BigDecimal contadoYapePlin;

    @NotNull(message = "Indique lo cobrado con tarjeta en el POS (0 si no hay)")
    @DecimalMin(value = "0.00", message = "El monto con tarjeta no puede ser negativo")
    private BigDecimal contadoTarjeta;

    @Size(max = 200, message = "La observación no debe superar 200 caracteres")
    private String observacion;
}
