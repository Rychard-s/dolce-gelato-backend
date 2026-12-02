package com.dolcegelato.backend.controller;

import com.dolcegelato.backend.model.HistorialEstado;
import com.dolcegelato.backend.service.HistorialEstadoService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

// Historial de estados: solo lectura. Los registros los crea el sistema al cambiar un pedido
@RestController
@RequestMapping("/api/historial-estados")
@RequiredArgsConstructor
public class HistorialEstadoController {

    private final HistorialEstadoService historialService;

    // Atención y admin: línea de tiempo de un pedido
    @GetMapping("/pedido/{pedidoId}")
    public ResponseEntity<List<HistorialEstado>> porPedido(@PathVariable Long pedidoId) {
        return ResponseEntity.ok(historialService.listarPorPedido(pedidoId));
    }

    // Admin: eventos de los pedidos de un rango. Ej: ?desde=2026-11-01&hasta=2026-11-30
    @GetMapping
    public ResponseEntity<List<HistorialEstado>> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return ResponseEntity.ok(historialService.listar(desde, hasta));
    }
}
