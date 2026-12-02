package com.dolcegelato.backend.dto;

import com.dolcegelato.backend.model.MetodoPago;
import com.dolcegelato.backend.model.TipoComprobante;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

// Venta en el mostrador: el cliente está en el local y paga en el momento. Tampoco trae precios
@Getter @Setter
@NoArgsConstructor
public class VentaLocalRequest {

    // Opcional: si no se envía, queda "Cliente en tienda"
    @Size(max = 80, message = "El nombre no debe superar 80 caracteres")
    private String nombreCliente;

    @NotNull(message = "El método de pago es obligatorio (EFECTIVO, YAPE, PLIN o TARJETA)")
    private MetodoPago metodoPago;

    // Solo efectivo: con cuánto paga (para calcular el vuelto). Opcional
    @DecimalMin(value = "0.00", message = "El monto con el que paga no puede ser negativo")
    private BigDecimal pagaCon;

    private TipoComprobante tipoComprobante;

    @Size(max = 11, message = "El documento no debe superar 11 dígitos")
    private String documento;

    @Size(max = 120, message = "La razón social no debe superar 120 caracteres")
    private String razonSocial;

    @NotEmpty(message = "La venta debe tener al menos un producto")
    @Valid
    private List<ItemPedidoRequest> items = new ArrayList<>();
}
