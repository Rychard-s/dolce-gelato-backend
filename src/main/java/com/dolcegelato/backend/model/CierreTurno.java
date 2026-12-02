package com.dolcegelato.backend.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

// Cuadre de caja al cambiar de turno: lo que el sistema dice que se cobró (esperado)
// frente a lo que el personal contó (contado). Los pagos en línea (Yape desde la web) no entran: llegan a la cuenta del negocio
@Entity
@Table(name = "cierres_turno")
@Getter @Setter
@NoArgsConstructor
public class CierreTurno {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    // Copia del nombre de la cuenta (ej. "Atención - turno mañana")
    @Column(nullable = false, length = 80)
    private String nombreUsuario;

    // Primer cobro incluido en el cierre
    @Column(nullable = false)
    private LocalDateTime desde;

    @Column(nullable = false)
    private LocalDateTime cerradoEn;

    // Cantidad de pedidos cobrados en el turno
    private int pedidos;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal esperadoEfectivo = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal contadoEfectivo = BigDecimal.ZERO;

    // Yape y Plin juntos: se revisan en el celular del negocio
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal esperadoYapePlin = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal contadoYapePlin = BigDecimal.ZERO;

    // Tarjeta en el POS: se compara con el cierre del POS
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal esperadoTarjeta = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal contadoTarjeta = BigDecimal.ZERO;

    // Deliveries cobrados en efectivo que el repartidor aún no entregaba al cerrar
    private int pendientesPorRendir;

    @Column(length = 200)
    private String observacion;

    @Transient
    public BigDecimal getTotalEsperado() {
        return esperadoEfectivo.add(esperadoYapePlin).add(esperadoTarjeta);
    }

    @Transient
    public BigDecimal getTotalContado() {
        return contadoEfectivo.add(contadoYapePlin).add(contadoTarjeta);
    }

    // Positivo = sobra dinero; negativo = falta
    @Transient
    public BigDecimal getDiferencia() {
        return getTotalContado().subtract(getTotalEsperado());
    }
}
