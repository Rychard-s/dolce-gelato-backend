package com.dolcegelato.backend.controller;

import com.dolcegelato.backend.dto.CambioEstadoRequest;
import com.dolcegelato.backend.dto.CotizacionResponse;
import com.dolcegelato.backend.dto.PaginaResponse;
import com.dolcegelato.backend.dto.ReporteVentas;
import com.dolcegelato.backend.dto.MotivoRequest;
import com.dolcegelato.backend.dto.PagoRequest;
import com.dolcegelato.backend.dto.PedidoRequest;
import com.dolcegelato.backend.dto.SeguimientoResponse;
import com.dolcegelato.backend.dto.VentaLocalRequest;
import com.dolcegelato.backend.model.EstadoPedido;
import com.dolcegelato.backend.model.Pedido;
import com.dolcegelato.backend.service.PedidoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

// Los pedidos no se editan ni se borran: se cancelan (queda el historial)
@RestController
@RequestMapping("/api/pedidos")
@RequiredArgsConstructor
public class PedidoController {

    private final PedidoService pedidoService;

    // Pantalla de cocina: pedidos con hamburguesas, sándwiches o piqueos por preparar
    @GetMapping("/cocina")
    public ResponseEntity<List<Pedido>> cocina() {
        return ResponseEntity.ok(pedidoService.listarCocina());
    }

    // Cola de atención. Sin parámetro: todos los que están en curso. Ej: ?estado=RECIBIDO
    @GetMapping
    public ResponseEntity<List<Pedido>> listar(@RequestParam(required = false) EstadoPedido estado) {
        return ResponseEntity.ok(pedidoService.listar(estado));
    }

    // Cliente con sesión: sus pedidos (el usuario sale del JWT, no de la URL)
    @GetMapping("/mios")
    public ResponseEntity<List<Pedido>> misPedidos(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.misPedidos(jwt.getSubject()));
    }

    // Admin: reporte de ventas. Ej: /api/pedidos/reporte?desde=2026-11-01&hasta=2026-11-30
    @GetMapping("/reporte")
    public ResponseEntity<ReporteVentas> reporte(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return ResponseEntity.ok(pedidoService.reporte(desde, hasta));
    }

    // Admin: historial paginado. Ej: /api/pedidos/historial?desde=2026-11-01&hasta=2026-11-30&pagina=0&tamanio=10
    @GetMapping("/historial")
    public ResponseEntity<PaginaResponse<Pedido>> historial(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) EstadoPedido estado,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "10") int tamanio) {
        return ResponseEntity.ok(pedidoService.historial(desde, hasta, estado, pagina, tamanio));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Pedido> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(pedidoService.buscarPorId(id));
    }

    // Público: el cliente consulta con su código
    @GetMapping("/seguimiento/{codigo}")
    public ResponseEntity<SeguimientoResponse> seguimiento(@PathVariable String codigo) {
        return ResponseEntity.ok(pedidoService.seguimiento(codigo));
    }

    // Público: el cliente hace su pedido. Si envía su JWT de CLIENTE, el pedido queda en "Mis pedidos"
    @PostMapping
    public ResponseEntity<Pedido> crear(@Valid @RequestBody PedidoRequest request, @AuthenticationPrincipal Jwt jwt) {
        String cliente = jwt != null && "CLIENTE".equals(jwt.getClaimAsString("rol")) ? jwt.getSubject() : null;
        return ResponseEntity.status(HttpStatus.CREATED).body(pedidoService.crear(request, cliente));
    }

    // Público: calcula el total antes de confirmar (no guarda nada). Se muestra antes de pagar con Yape
    @PostMapping("/cotizar")
    public ResponseEntity<CotizacionResponse> cotizar(@Valid @RequestBody PedidoRequest request) {
        return ResponseEntity.ok(pedidoService.cotizar(request));
    }

    // Atención: venta en el mostrador (el cliente está en el local y paga en el momento)
    @PostMapping("/local")
    public ResponseEntity<Pedido> venderEnLocal(@Valid @RequestBody VentaLocalRequest request,
                                                @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED).body(pedidoService.venderEnLocal(request, jwt.getSubject()));
    }

    // Atención: cambia el estado. Quién lo hizo sale del JWT y queda en el historial
    @PatchMapping("/{id}/estado")
    public ResponseEntity<Pedido> cambiarEstado(@PathVariable Long id, @Valid @RequestBody CambioEstadoRequest request,
                                                @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.cambiarEstado(id, request, jwt.getSubject()));
    }

    // Cocina: terminó su parte del pedido
    @PatchMapping("/{id}/cocina-lista")
    public ResponseEntity<Pedido> marcarCocinaLista(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.marcarCocinaLista(id, jwt.getSubject()));
    }

    // ===== Entrega y pago (el pago va dentro de la entrega) =====

    // Repartidor (o atención): deliveries por preparar, listos para salir y en camino
    @GetMapping("/reparto")
    public ResponseEntity<List<Pedido>> reparto() {
        return ResponseEntity.ok(pedidoService.listarReparto());
    }

    // Efectivo que el repartidor cobró y todavía no entrega a atención
    @GetMapping("/por-rendir")
    public ResponseEntity<List<Pedido>> porRendir() {
        return ResponseEntity.ok(pedidoService.listarPorRendir());
    }

    // Repartidor: "Salí" (LISTO -> EN_CAMINO)
    @PatchMapping("/{id}/salida")
    public ResponseEntity<Pedido> salir(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.salir(id, jwt.getSubject()));
    }

    // Entregar. Recojo sin pagar: atención envía cómo pagó ("Cobrar y entregar").
    // Delivery: el repartidor lo marca y, si era en efectivo, queda cobrado y por rendir. El cuerpo es opcional
    @PatchMapping("/{id}/entregar")
    public ResponseEntity<Pedido> entregar(@PathVariable Long id, @Valid @RequestBody(required = false) PagoRequest pago,
                                           @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.entregar(id, pago, jwt.getSubject()));
    }

    // Repartidor: "No se pudo entregar" con el motivo (el pedido se cancela)
    @PatchMapping("/{id}/no-entregado")
    public ResponseEntity<Pedido> noEntregado(@PathVariable Long id, @Valid @RequestBody MotivoRequest request,
                                              @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.noEntregado(id, request.getMotivo(), jwt.getSubject()));
    }

    // Atención: "Recibí S/ X" del repartidor; el efectivo entra a su caja
    @PatchMapping("/{id}/recibir-efectivo")
    public ResponseEntity<Pedido> recibirEfectivo(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(pedidoService.recibirEfectivo(id, jwt.getSubject()));
    }
}
