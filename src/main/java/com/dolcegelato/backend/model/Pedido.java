package com.dolcegelato.backend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@Entity
@Table(name = "pedidos")
@Getter @Setter
@NoArgsConstructor
public class Pedido {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // RN-14: código aleatorio para que el cliente consulte su pedido
    @Column(nullable = false, unique = true, length = 10)
    private String codigoSeguimiento;

    @Column(nullable = false, length = 80)
    private String nombreCliente;

    // En las ventas del mostrador puede quedar vacío
    @Column(length = 15)
    private String telefono;

    // WEB: lo hizo el cliente desde la página. LOCAL: venta en el mostrador. null (pedidos antiguos) = WEB
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private Canal canal;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TipoEntrega tipoEntrega;

    // Solo para delivery
    @Column(length = 150)
    private String direccion;

    @Column(length = 150)
    private String referencia;

    @ManyToOne
    @JoinColumn(name = "zona_id")
    private ZonaEntrega zona;

    @Column(nullable = false, precision = 6, scale = 2)
    private BigDecimal costoEnvio = BigDecimal.ZERO;

    // null = "lo antes posible"
    private LocalTime horaSolicitada;

    // RN-12: total = subtotal - descuento + envío (lo calcula el servidor)
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal descuento = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal total = BigDecimal.ZERO;

    // RN-13: promoción aplicada (una sola por pedido)
    @ManyToOne
    @JoinColumn(name = "promocion_id")
    private Promocion promocion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private EstadoPedido estado;

    @Column(length = 200)
    private String motivoCancelacion;

    // RN-11
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private MetodoPago metodoPago;

    private boolean pagado;

    // Efectivo: con cuánto paga el cliente, para llevar el vuelto (opcional)
    @Column(precision = 10, scale = 2)
    private BigDecimal pagaCon;

    // Pago en línea (Yape desde la web): se cobra al crear el pedido y queda confirmado
    private boolean pagoEnLinea;

    // Número de operación que devuelve la pasarela, para ubicar el pago
    @Column(length = 60)
    private String referenciaPago;

    private LocalDateTime pagadoEn;

    // Delivery en efectivo: el repartidor ya cobró pero todavía no entrega la plata a atención.
    // Pasa a false cuando atención pulsa "Recibí" y el monto entra a su caja
    private boolean porRendir;

    // true si atención marcó la salida o la entrega en lugar del repartidor (respaldo).
    // El admin lo ve en el reporte: si pasa seguido, el repartidor no está usando su panel
    private boolean marcadoPorRespaldo;

    // Motorizado que llevó el pedido (lo marca al pulsar "Salí")
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "repartidor_id")
    private Usuario repartidor;

    // Cuenta de atención que tiene el dinero en su caja (para el cierre de turno).
    // En delivery en efectivo se llena cuando atención recibe la plata del repartidor
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "cobrado_por_id")
    private Usuario cobradoPor;

    // Cierre de turno en el que se rindió este cobro (null = todavía no se cierra)
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "cierre_id")
    private CierreTurno cierre;

    // ===== Cocina (línea Burger) =====
    // true si el pedido tiene algo que prepara el cocinero (hamburguesas, sándwiches, piqueos)
    private boolean llevaCocina;

    // true cuando la cocina terminó su parte. Sin esto, el pedido no puede pasar a LISTO
    private boolean cocinaLista;

    // ===== Comprobante (lo pide el cliente al hacer el pedido) =====
    // Las columnas aceptan null para no afectar los pedidos antiguos: null se trata como BOLETA
    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private TipoComprobante tipoComprobante;

    // DNI (8 dígitos) para boleta o RUC (11 dígitos) para factura
    @Column(length = 11)
    private String documento;

    // Solo para factura
    @Column(length = 120)
    private String razonSocial;

    // Cliente registrado que hizo el pedido (null si pidió sin cuenta).
    // @JsonIgnore: el JSON del pedido no expone los datos de la cuenta
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "usuario_id")
    private Usuario cliente;

    // Tiempo estimado en minutos: preparación + traslado si es delivery
    private Integer minutosEstimados;

    @Column(nullable = false)
    private LocalDateTime creadoEn;

    // Un pedido tiene muchos detalles; se guardan junto con el pedido (cascade)
    @OneToMany(mappedBy = "pedido", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<DetallePedido> detalles = new ArrayList<>();

    public void agregarDetalle(DetallePedido detalle) {
        detalle.setPedido(this);
        detalles.add(detalle);
    }

    // Hora aproximada en que el pedido estará listo (recojo) o llegará (delivery). Sale en el JSON
    @Transient
    public LocalTime getHoraEstimada() {
        if (horaSolicitada != null) {
            return horaSolicitada; // pedido programado: se entrega a la hora elegida
        }
        if (creadoEn == null || minutosEstimados == null) {
            return null;
        }
        return creadoEn.toLocalTime().plusMinutes(minutosEstimados).withSecond(0).withNano(0);
    }

    // Quién cobró (sale en el JSON sin exponer la cuenta)
    @Transient
    public String getCobradoPorNombre() {
        return cobradoPor != null ? cobradoPor.getNombre() : null;
    }

    @Transient
    public String getRepartidorNombre() {
        return repartidor != null ? repartidor.getNombre() : null;
    }

    // Vuelto que debe llevar el repartidor o dar el mostrador (solo si pagó en efectivo con un monto mayor)
    @Transient
    public BigDecimal getVuelto() {
        if (pagaCon == null || total == null || pagaCon.compareTo(total) <= 0) {
            return null;
        }
        return pagaCon.subtract(total);
    }

    // RN-10: a qué estados puede pasar desde el actual (sale en el JSON para el panel de atención)
    @Transient
    public Set<EstadoPedido> getEstadosSiguientes() {
        if (estado == null) {
            return EnumSet.noneOf(EstadoPedido.class);
        }
        return switch (estado) {
            case RECIBIDO -> EnumSet.of(EstadoPedido.EN_PREPARACION, EstadoPedido.CANCELADO);
            // RN-15: si lleva cocina, solo pasa a LISTO cuando la cocina terminó su parte
            case EN_PREPARACION -> llevaCocina && !cocinaLista
                    ? EnumSet.of(EstadoPedido.CANCELADO)
                    : EnumSet.of(EstadoPedido.LISTO, EstadoPedido.CANCELADO);
            // Recojo: se cancela si el cliente nunca vino. Delivery: sale el repartidor
            case LISTO -> tipoEntrega == TipoEntrega.DELIVERY
                    ? EnumSet.of(EstadoPedido.EN_CAMINO, EstadoPedido.CANCELADO)
                    : EnumSet.of(EstadoPedido.ENTREGADO, EstadoPedido.CANCELADO);
            // CANCELADO = "no se pudo entregar" (cliente ausente, dirección errada)
            case EN_CAMINO -> EnumSet.of(EstadoPedido.ENTREGADO, EstadoPedido.CANCELADO);
            default -> EnumSet.noneOf(EstadoPedido.class); // ENTREGADO y CANCELADO son finales
        };
    }
}