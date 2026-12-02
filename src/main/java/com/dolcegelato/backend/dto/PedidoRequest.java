package com.dolcegelato.backend.dto;

import com.dolcegelato.backend.model.MetodoPago;
import com.dolcegelato.backend.model.TipoComprobante;
import com.dolcegelato.backend.model.TipoEntrega;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

// Lo que envía el cliente al hacer su pedido. Nunca trae precios ni total.
@Getter @Setter
@NoArgsConstructor
public class PedidoRequest {

    @NotBlank(message = "El nombre es obligatorio")
    @Size(max = 80, message = "El nombre no debe superar 80 caracteres")
    private String nombreCliente;

    @NotBlank(message = "El teléfono es obligatorio")
    @Pattern(regexp = "9\\d{8}", message = "El teléfono debe tener 9 dígitos y empezar con 9")
    private String telefono;

    @NotNull(message = "Indique RECOJO o DELIVERY")
    private TipoEntrega tipoEntrega;

    @Size(max = 150, message = "La dirección no debe superar 150 caracteres")
    private String direccion;

    @Size(max = 150, message = "La referencia no debe superar 150 caracteres")
    private String referencia;

    private Long zonaId;

    // Opcional: si no se envía, es "lo antes posible"
    private LocalTime horaSolicitada;

    // Si no se envía, se emite boleta
    private TipoComprobante tipoComprobante;

    // DNI (8 dígitos) o RUC (11 dígitos). Las reglas se validan en PedidoService
    @Size(max = 11, message = "El documento no debe superar 11 dígitos")
    private String documento;

    @Size(max = 120, message = "La razón social no debe superar 120 caracteres")
    private String razonSocial;

    // ===== Pago =====
    // Pago al recibir (por defecto): recojo paga en caja al recoger; delivery paga en efectivo al repartidor.
    // YAPE: paga ahora desde la web con su celular y el código de aprobación de su app Yape
    private MetodoPago metodoPago;

    // Solo delivery en efectivo: con cuánto paga, para que el repartidor lleve el vuelto
    @DecimalMin(value = "0.00", message = "El monto con el que paga no puede ser negativo")
    private BigDecimal pagaCon;

    // Solo YAPE: celular asociado a su Yape
    @Pattern(regexp = "9\\d{8}", message = "El celular de Yape debe tener 9 dígitos y empezar con 9")
    private String celularYape;

    // Solo YAPE: código de aprobación de 6 dígitos (en la app Yape, menú > Código de aprobación)
    @Pattern(regexp = "\\d{6}", message = "El código de aprobación de Yape tiene 6 dígitos")
    private String codigoAprobacion;

    @NotEmpty(message = "El pedido debe tener al menos un producto")
    @Valid
    private List<ItemPedidoRequest> items = new ArrayList<>();
}