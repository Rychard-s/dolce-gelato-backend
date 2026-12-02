package com.dolcegelato.backend.repository;

import com.dolcegelato.backend.model.HistorialEstado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface HistorialEstadoRepository extends JpaRepository<HistorialEstado, Long> {

    // Línea de tiempo de un pedido, en orden
    List<HistorialEstado> findByPedidoIdOrderByFechaAscIdAsc(Long pedidoId);

    // Eventos de los pedidos creados en un rango (para medir tiempos de atención)
    @Query("SELECT h FROM HistorialEstado h WHERE h.pedido.creadoEn >= :inicio AND h.pedido.creadoEn < :fin " +
           "ORDER BY h.fecha, h.id")
    List<HistorialEstado> listarDePedidosEntre(@Param("inicio") LocalDateTime inicio,
                                               @Param("fin") LocalDateTime fin);
}
