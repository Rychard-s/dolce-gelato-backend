package com.dolcegelato.backend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

// Registro de todo lo que le pasa a un pedido: quién lo hizo y a qué hora.
// Con esto se arma la línea de tiempo del pedido y se miden los tiempos de atención
@Entity
@Table(name = "historial_estados")
@Getter @Setter
@NoArgsConstructor
public class HistorialEstado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(optional = false)
    @JoinColumn(name = "pedido_id", nullable = false)
    private Pedido pedido;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private TipoEvento tipo;

    // Solo en CREADO y CAMBIO_ESTADO
    @Enumerated(EnumType.STRING)
    @Column(length = 15)
    private EstadoPedido estadoAnterior;

    @Enumerated(EnumType.STRING)
    @Column(length = 15)
    private EstadoPedido estadoNuevo;

    // Texto para mostrar (ej. "Pago registrado: Efectivo", "Cancelado: el cliente no contestó")
    @Column(nullable = false, length = 200)
    private String descripcion;

    // Cuenta que hizo el cambio (null = el cliente desde la web)
    @JsonIgnore
    @ManyToOne
    @JoinColumn(name = "usuario_id")
    private Usuario usuario;

    // Copia del nombre al momento del cambio: si luego se edita la cuenta, el historial no cambia
    @Column(nullable = false, length = 80)
    private String realizadoPor;

    @Column(nullable = false)
    private LocalDateTime fecha;

    @Transient
    public Long getPedidoId() {
        return pedido != null ? pedido.getId() : null;
    }

    @Transient
    public String getCodigoPedido() {
        return pedido != null ? pedido.getCodigoSeguimiento() : null;
    }
}
