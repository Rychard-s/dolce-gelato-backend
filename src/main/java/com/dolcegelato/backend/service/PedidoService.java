package com.dolcegelato.backend.service;

import com.dolcegelato.backend.dto.*;
import com.dolcegelato.backend.exception.AccesoDenegadoException;
import com.dolcegelato.backend.exception.RecursoNoEncontradoException;
import com.dolcegelato.backend.exception.ReglaNegocioException;
import com.dolcegelato.backend.model.*;
import com.dolcegelato.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PedidoService {

    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final int MINUTOS_CORTE = 15; // RN-09: no se aceptan pedidos 15 min antes del cierre
    private static final String CARACTERES_CODIGO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sin O, 0, I, 1
    private static final int LARGO_CODIGO = 8;
    private static final BigDecimal CIEN = new BigDecimal("100");
    private static final String NOMBRE_CLIENTE_LOCAL = "Cliente en tienda";

    // Delivery en efectivo: el repartidor sale con el vuelto exacto, hasta S/ 100
    private static final BigDecimal VUELTO_MAXIMO_DELIVERY = new BigDecimal("100");

    // SUNAT: en boletas desde S/ 700 se debe identificar al cliente con su DNI
    private static final BigDecimal MONTO_BOLETA_CON_DNI = new BigDecimal("700");

    // Tiempo estimado: preparación por defecto, extra por pedidos grandes y traslado en moto
    private static final int MINUTOS_PREPARACION_DEFECTO = 5;
    private static final int UNIDADES_PEDIDO_GRANDE = 6;
    private static final int MINUTOS_PEDIDO_GRANDE = 5;
    private static final int MINUTOS_TRASLADO_DELIVERY = 25;

    private final SecureRandom random = new SecureRandom();

    private final PedidoRepository pedidoRepository;
    private final ProductoRepository productoRepository;
    private final SaborRepository saborRepository;
    private final ToppingRepository toppingRepository;
    private final OpcionRepository opcionRepository;
    private final ZonaEntregaRepository zonaRepository;
    private final PromocionService promocionService;
    private final UsuarioRepository usuarioRepository;
    private final HistorialEstadoService historialService;
    private final PasarelaYape pasarelaYape;

    private static final int TAMANIO_MAXIMO_PAGINA = 50;

    // ===================== CONSULTAS =====================

    // Cola de cocina: por estado, o todos los que están en curso
    public List<Pedido> listar(EstadoPedido estado) {
        if (estado != null) {
            return pedidoRepository.findByEstadoOrderByCreadoEnAsc(estado);
        }
        return pedidoRepository.findByEstadoNotInOrderByCreadoEnAsc(
                List.of(EstadoPedido.ENTREGADO, EstadoPedido.CANCELADO));
    }

    // Panel de reparto: deliveries en preparación (para saber qué viene), listos para salir y en camino
    public List<Pedido> listarReparto() {
        return pedidoRepository.findByTipoEntregaAndEstadoInOrderByCreadoEnAsc(TipoEntrega.DELIVERY,
                List.of(EstadoPedido.RECIBIDO, EstadoPedido.EN_PREPARACION, EstadoPedido.LISTO, EstadoPedido.EN_CAMINO));
    }

    // Efectivo que el repartidor cobró y todavía no entrega a atención
    public List<Pedido> listarPorRendir() {
        return pedidoRepository.findByPorRendirTrueOrderByPagadoEnAsc();
    }

    // Pantalla de cocina: solo lo que el cocinero tiene que preparar (línea Burger), los más antiguos primero
    public List<Pedido> listarCocina() {
        return pedidoRepository.findByEstadoAndLlevaCocinaTrueAndCocinaListaFalseOrderByCreadoEnAsc(
                EstadoPedido.EN_PREPARACION);
    }

    public Pedido buscarPorId(Long id) {
        return pedidoRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Pedido no encontrado con id " + id));
    }

    // RN-14: consulta pública, solo devuelve el estado
    public SeguimientoResponse seguimiento(String codigo) {
        Pedido pedido = pedidoRepository.findByCodigoSeguimiento(codigo.trim().toUpperCase())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe un pedido con el código " + codigo));
        return new SeguimientoResponse(pedido.getCodigoSeguimiento(), pedido.getEstado(),
                pedido.getTipoEntrega(), pedido.getTotal(), pedido.getHoraSolicitada(), pedido.getCreadoEn(),
                pedido.getMinutosEstimados(), pedido.getHoraEstimada());
    }

    // "Mis pedidos": los del cliente que inició sesión
    public List<Pedido> misPedidos(String username) {
        Usuario cliente = buscarCliente(username);
        return pedidoRepository.findTop20ByClienteIdOrderByCreadoEnDesc(cliente.getId());
    }

    // ===================== REPORTES (ADMIN) =====================

    public ReporteVentas reporte(LocalDate desde, LocalDate hasta) {
        RangoFechas rango = RangoFechas.de(desde, hasta, LocalDate.now(ZONA_LIMA));
        List<Pedido> pedidos = pedidoRepository.listarEntre(rango.inicio(), rango.fin());

        int entregados = 0, cancelados = 0, enCurso = 0, recojo = 0, delivery = 0;
        int pedidosLocal = 0, pedidosWeb = 0, porRespaldo = 0;
        BigDecimal ventas = BigDecimal.ZERO, descuentos = BigDecimal.ZERO, envios = BigDecimal.ZERO;
        BigDecimal ventasLocal = BigDecimal.ZERO, ventasWeb = BigDecimal.ZERO, ventasEnLinea = BigDecimal.ZERO;
        Map<LocalDate, VentaPorDia> porDia = new TreeMap<>();
        int[] porHora = new int[24];

        for (Pedido p : pedidos) {
            if (p.getEstado() != EstadoPedido.CANCELADO) {
                porHora[p.getCreadoEn().getHour()]++;
            }
            switch (p.getEstado()) {
                case CANCELADO -> cancelados++;
                case ENTREGADO -> {
                    entregados++;
                    if (p.getCanal() == Canal.LOCAL) {
                        pedidosLocal++;
                        ventasLocal = ventasLocal.add(p.getTotal());
                    } else {
                        // Recojo y delivery se cuentan solo en los pedidos web
                        pedidosWeb++;
                        ventasWeb = ventasWeb.add(p.getTotal());
                        if (p.getTipoEntrega() == TipoEntrega.DELIVERY) {
                            delivery++;
                            if (p.isMarcadoPorRespaldo()) porRespaldo++;
                        } else {
                            recojo++;
                        }
                    }
                    if (p.isPagoEnLinea()) {
                        ventasEnLinea = ventasEnLinea.add(p.getTotal());
                    }
                    ventas = ventas.add(p.getTotal());
                    descuentos = descuentos.add(p.getDescuento());
                    envios = envios.add(p.getCostoEnvio());
                    LocalDate dia = p.getCreadoEn().toLocalDate();
                    VentaPorDia anterior = porDia.get(dia);
                    porDia.put(dia, anterior == null
                            ? new VentaPorDia(dia, 1, p.getTotal())
                            : new VentaPorDia(dia, anterior.getPedidos() + 1, anterior.getMonto().add(p.getTotal())));
                }
                default -> enCurso++;
            }
        }
        BigDecimal ticketPromedio = entregados == 0
                ? BigDecimal.ZERO
                : ventas.divide(BigDecimal.valueOf(entregados), 2, RoundingMode.HALF_UP);

        return new ReporteVentas(rango.desde(), rango.hasta(), entregados, cancelados, enCurso, recojo, delivery,
                ventas, descuentos, envios, ticketPromedio,
                pedidoRepository.ventasPorMetodo(EstadoPedido.ENTREGADO, rango.inicio(), rango.fin()),
                pedidoRepository.ventasPorPromocion(EstadoPedido.ENTREGADO, rango.inicio(), rango.fin()),
                new ArrayList<>(porDia.values()),
                pedidosLocal, ventasLocal, pedidosWeb, ventasWeb, ventasEnLinea,
                pedidosPorHora(porHora),
                historialService.tiempos(rango.inicio(), rango.fin()),
                porRespaldo);
    }

    // Desde la primera hora con pedidos hasta la última (las horas sin pedidos del medio salen en 0)
    private static List<PedidosPorHora> pedidosPorHora(int[] porHora) {
        int primera = -1, ultima = -1;
        for (int hora = 0; hora < porHora.length; hora++) {
            if (porHora[hora] > 0) {
                if (primera < 0) primera = hora;
                ultima = hora;
            }
        }
        List<PedidosPorHora> lista = new ArrayList<>();
        for (int hora = primera; primera >= 0 && hora <= ultima; hora++) {
            lista.add(new PedidosPorHora(hora, porHora[hora]));
        }
        return lista;
    }

    // Historial paginado: los más recientes primero
    public PaginaResponse<Pedido> historial(LocalDate desde, LocalDate hasta, EstadoPedido estado, int pagina, int tamanio) {
        RangoFechas rango = RangoFechas.de(desde, hasta, LocalDate.now(ZONA_LIMA));
        if (pagina < 0) {
            throw new ReglaNegocioException("La página empieza en 0");
        }
        if (tamanio < 1 || tamanio > TAMANIO_MAXIMO_PAGINA) {
            throw new ReglaNegocioException("El tamaño de página debe estar entre 1 y " + TAMANIO_MAXIMO_PAGINA);
        }
        PageRequest pageRequest = PageRequest.of(pagina, tamanio, Sort.by(Sort.Direction.DESC, "creadoEn"));
        return PaginaResponse.de(pedidoRepository.historial(rango.inicio(), rango.fin(), estado, pageRequest));
    }

    // ===================== CREAR PEDIDO =====================

    // Total calculado por el servidor antes de confirmar. No guarda nada
    public CotizacionResponse cotizar(PedidoRequest request) {
        Pedido pedido = armarPedidoWeb(request);
        return new CotizacionResponse(pedido.getSubtotal(), pedido.getDescuento(), pedido.getCostoEnvio(),
                pedido.getTotal(), pedido.getPromocion() != null ? pedido.getPromocion().getTitulo() : null,
                pedido.getMinutosEstimados());
    }

    // Pedido sin cuenta (invitado)
    public Pedido crear(PedidoRequest request) {
        return crear(request, null);
    }

    // Pedido web. usernameCliente: si el cliente inició sesión, el pedido queda en "Mis pedidos".
    // Si eligió YAPE, se cobra en este momento con la pasarela (celular + código de aprobación)
    @Transactional
    public Pedido crear(PedidoRequest request, String usernameCliente) {
        // 1 a 8: productos, reglas, promoción, total, comprobante y tiempo estimado
        Pedido pedido = armarPedidoWeb(request);
        if (usernameCliente != null) {
            pedido.setCliente(buscarCliente(usernameCliente));
        }

        // 9. Forma de pago (RN-11): Yape ahora, o al recibir (recojo en caja, delivery en efectivo)
        boolean yapeEnLinea = validarPagoWeb(request, pedido);

        // 10. Código de seguimiento y estado inicial (RN-14, RN-10)
        pedido.setCodigoSeguimiento(generarCodigoUnico());
        pedido.setEstado(EstadoPedido.RECIBIDO);
        pedido.setCreadoEn(LocalDateTime.now(ZONA_LIMA));

        // Se guarda primero. Si luego la pasarela rechaza el pago, @Transactional deshace todo y no queda el pedido
        pedido = pedidoRepository.saveAndFlush(pedido);
        historialService.registrar(pedido, TipoEvento.CREADO, null, EstadoPedido.RECIBIDO,
                "Pedido web recibido (" + (pedido.getTipoEntrega() == TipoEntrega.DELIVERY ? "delivery" : "recojo") + ")",
                null);

        // 11. Pago con Yape: se cobra el total que calculó el servidor, nunca uno enviado por el navegador
        if (yapeEnLinea) {
            String operacion = pasarelaYape.cobrar(pedido.getTotal(), request.getCelularYape(),
                    request.getCodigoAprobacion(), "Dolce Gelato - pedido " + pedido.getCodigoSeguimiento());
            pedido.setPagado(true);
            pedido.setPagoEnLinea(true);
            pedido.setReferenciaPago(operacion);
            pedido.setPagadoEn(LocalDateTime.now(ZONA_LIMA));
            pedido = pedidoRepository.save(pedido);
            historialService.registrar(pedido, TipoEvento.PAGO, null, null,
                    "Pagado con " + pasarelaYape.nombre() + " desde el celular ***" + ultimos3(request.getCelularYape())
                            + ". Operación " + operacion, null);
        }
        return pedido;
    }

    // Venta en el mostrador (RN-18): el cliente está en el local y paga en el momento.
    // Solo helados: queda ENTREGADO al instante. Con algo de la línea Burger: pasa directo a cocina
    @Transactional
    public Pedido venderEnLocal(VentaLocalRequest request, String username) {
        Usuario personal = buscarPersonal(username);
        LocalDateTime ahora = LocalDateTime.now(ZONA_LIMA);

        Pedido pedido = new Pedido();
        pedido.setCanal(Canal.LOCAL);
        pedido.setTipoEntrega(TipoEntrega.RECOJO);
        pedido.setNombreCliente(esVacio(request.getNombreCliente())
                ? NOMBRE_CLIENTE_LOCAL : request.getNombreCliente().trim());

        agregarProductos(pedido, request.getItems(), ahora.toLocalTime(), TipoEntrega.RECOJO);
        aplicarMejorPromocion(pedido);   // aquí sí valen las promociones "solo en tienda"
        calcularTotal(pedido);
        validarComprobante(request.getTipoComprobante(), request.getDocumento(), request.getRazonSocial(), pedido);
        pedido.setMinutosEstimados(calcularMinutosEstimados(pedido));

        // Se cobra en el momento
        pedido.setMetodoPago(request.getMetodoPago());
        validarPagaCon(request.getMetodoPago(), request.getPagaCon(), pedido);
        pedido.setPagado(true);
        pedido.setPagadoEn(ahora);
        pedido.setCobradoPor(personal);

        EstadoPedido inicial = pedido.isLlevaCocina() ? EstadoPedido.EN_PREPARACION : EstadoPedido.ENTREGADO;
        pedido.setEstado(inicial);
        pedido.setCodigoSeguimiento(generarCodigoUnico());
        pedido.setCreadoEn(ahora);

        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.CREADO, null, inicial,
                inicial == EstadoPedido.ENTREGADO
                        ? "Venta en mostrador, entregada al momento"
                        : "Venta en mostrador, pasa a cocina", personal);
        historialService.registrar(pedido, TipoEvento.PAGO, null, null,
                "Pago registrado: " + nombreMetodo(pedido.getMetodoPago()), personal);
        return pedido;
    }

    // Arma el pedido web con todas sus reglas, sin guardarlo (lo usan cotizar y crear)
    private Pedido armarPedidoWeb(PedidoRequest request) {
        LocalTime ahora = LocalTime.now(ZONA_LIMA);

        Pedido pedido = new Pedido();
        pedido.setCanal(Canal.WEB);
        pedido.setNombreCliente(request.getNombreCliente().trim());
        pedido.setTelefono(request.getTelefono());
        pedido.setTipoEntrega(request.getTipoEntrega());

        // 1. Hora del pedido (ahora o programada)
        LocalTime hora = validarHoraSolicitada(request.getHoraSolicitada(), ahora);
        pedido.setHoraSolicitada(request.getHoraSolicitada());

        // 2. Datos de entrega (RN-05, RN-06)
        ZonaEntrega zona = validarDatosEntrega(request, pedido);

        // 3. Cada producto con sus reglas (RN-01 a RN-04, RN-07, RN-09)
        agregarProductos(pedido, request.getItems(), hora, request.getTipoEntrega());

        // 4. Delivery: pedido mínimo (RN-08) y costo de envío (RN-06)
        if (zona != null) {
            if (pedido.getSubtotal().compareTo(zona.getPedidoMinimo()) < 0) {
                throw new ReglaNegocioException("El pedido mínimo para delivery a " + zona.getNombre()
                        + " es S/ " + zona.getPedidoMinimo());
            }
            pedido.setCostoEnvio(zona.getCostoEnvio());
        }

        // 5. Mejor promoción vigente (RN-13)
        aplicarMejorPromocion(pedido);

        // 6. Total (RN-12)
        calcularTotal(pedido);

        // 7. Comprobante: boleta o factura (después del total, porque la boleta desde S/ 700 exige DNI)
        validarComprobante(request.getTipoComprobante(), request.getDocumento(), request.getRazonSocial(), pedido);

        // 8. Tiempo estimado de preparación (y traslado si es delivery)
        pedido.setMinutosEstimados(calcularMinutosEstimados(pedido));
        return pedido;
    }

    private void agregarProductos(Pedido pedido, List<ItemPedidoRequest> items, LocalTime hora, TipoEntrega tipoEntrega) {
        BigDecimal subtotal = BigDecimal.ZERO;
        for (ItemPedidoRequest item : items) {
            DetallePedido detalle = armarDetalle(item, hora, tipoEntrega);
            pedido.agregarDetalle(detalle);
            subtotal = subtotal.add(detalle.getSubtotal());
        }
        pedido.setSubtotal(subtotal);
        // RN-15: si lleva algo de la línea Burger, la cocina tiene que intervenir
        pedido.setLlevaCocina(pedido.getDetalles().stream().anyMatch(DetallePedido::isCocina));
    }

    private static void calcularTotal(Pedido pedido) {
        pedido.setTotal(pedido.getSubtotal().subtract(pedido.getDescuento()).add(pedido.getCostoEnvio()));
    }

    // RN-11. Pago web, pensado para que siempre haya un responsable del dinero:
    //  - YAPE: paga ahora desde la web (recojo o delivery). Llega pagado, nadie revisa un celular
    //  - Recojo sin Yape: paga en caja al recoger (atención usa "Cobrar y entregar")
    //  - Delivery sin Yape: efectivo al repartidor (el repartidor no lleva POS ni revisa Yape en la puerta)
    // Devuelve true si hay que cobrar con Yape ahora
    private boolean validarPagoWeb(PedidoRequest request, Pedido pedido) {
        MetodoPago metodo = request.getMetodoPago();
        if (metodo == MetodoPago.YAPE) {
            if (esVacio(request.getCelularYape()) || esVacio(request.getCodigoAprobacion())) {
                throw new ReglaNegocioException("Para pagar con Yape ingresa tu celular y el código de aprobación de tu app");
            }
            if (request.getPagaCon() != null) {
                throw new ReglaNegocioException("El monto con el que paga solo se indica al pagar en efectivo");
            }
            pedido.setMetodoPago(MetodoPago.YAPE);
            return true;
        }
        if (pedido.getTipoEntrega() == TipoEntrega.DELIVERY) {
            if (metodo != null && metodo != MetodoPago.EFECTIVO) {
                throw new ReglaNegocioException("En delivery se paga con Yape al hacer el pedido o en efectivo al repartidor");
            }
            pedido.setMetodoPago(MetodoPago.EFECTIVO);
            validarPagaCon(MetodoPago.EFECTIVO, request.getPagaCon(), pedido);
            if (pedido.getVuelto() != null && pedido.getVuelto().compareTo(VUELTO_MAXIMO_DELIVERY) > 0) {
                throw new ReglaNegocioException("El repartidor lleva como máximo S/ " + VUELTO_MAXIMO_DELIVERY
                        + " de vuelto. Indica un monto menor o paga con Yape");
            }
            return false;
        }
        // Recojo: se decide en caja al recoger
        if (metodo != null || request.getPagaCon() != null) {
            throw new ReglaNegocioException("En recojo pagas en caja al recoger, o con Yape al hacer el pedido");
        }
        pedido.setMetodoPago(null);
        return false;
    }

    // Efectivo: el monto con el que paga debe alcanzar para el total (se usa para el vuelto)
    private static void validarPagaCon(MetodoPago metodo, BigDecimal pagaCon, Pedido pedido) {
        if (pagaCon == null) {
            return;
        }
        if (metodo != MetodoPago.EFECTIVO) {
            throw new ReglaNegocioException("El monto con el que paga solo se indica al pagar en efectivo");
        }
        if (pagaCon.compareTo(pedido.getTotal()) < 0) {
            throw new ReglaNegocioException("El monto con el que paga (S/ " + pagaCon.setScale(2, RoundingMode.HALF_UP)
                    + ") es menor que el total (S/ " + pedido.getTotal() + ")");
        }
        pedido.setPagaCon(pagaCon.setScale(2, RoundingMode.HALF_UP));
    }

    // ===================== ESTADOS Y PAGO =====================
    // Regla de oro: ningún pedido llega a ENTREGADO sin pago, y cada sol tiene un responsable
    // (el cliente que pagó con Yape, el repartidor que trae el efectivo o la caja de atención).
    // Por eso el pago no tiene un botón suelto: va dentro de la acción de entregar

    // RN-10: solo se permiten los saltos definidos en Pedido.getEstadosSiguientes().
    // Cada cambio queda en el historial con quién y cuándo
    @Transactional
    public Pedido cambiarEstado(Long id, CambioEstadoRequest request, String username) {
        EstadoPedido nuevo = request.getEstado();
        // Salir y entregar tienen sus propias reglas (repartidor y pago)
        if (nuevo == EstadoPedido.EN_CAMINO) {
            return salir(id, username);
        }
        if (nuevo == EstadoPedido.ENTREGADO) {
            return entregar(id, null, username);
        }

        Usuario personal = buscarPersonal(username);
        Pedido pedido = buscarPorId(id);
        EstadoPedido anterior = pedido.getEstado();

        // RN-15: un pedido con hamburguesas no está listo hasta que la cocina termine
        if (nuevo == EstadoPedido.LISTO && anterior == EstadoPedido.EN_PREPARACION
                && pedido.isLlevaCocina() && !pedido.isCocinaLista()) {
            throw new ReglaNegocioException("La cocina todavía no termina su parte de este pedido");
        }
        validarSalto(pedido, nuevo);

        String descripcion = "Pasó a " + nombreEstado(nuevo);
        if (nuevo == EstadoPedido.CANCELADO) {
            if (esVacio(request.getMotivo())) {
                throw new ReglaNegocioException("Para cancelar un pedido debe indicar el motivo");
            }
            descripcion = cancelar(pedido, request.getMotivo().trim());
        }
        pedido.setEstado(nuevo);
        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.CAMBIO_ESTADO, anterior, nuevo, descripcion, personal);
        return pedido;
    }

    // Delivery: el motorizado sale con el pedido ("Salí"). Si no tiene celular, lo marca atención
    @Transactional
    public Pedido salir(Long id, String username) {
        Usuario personal = buscarPersonal(username);
        Pedido pedido = buscarPorId(id);
        if (pedido.getTipoEntrega() != TipoEntrega.DELIVERY) {
            throw new ReglaNegocioException("Solo los pedidos de delivery salen a reparto");
        }
        validarSalto(pedido, EstadoPedido.EN_CAMINO);
        EstadoPedido anterior = pedido.getEstado();
        if (personal.getRol() == Rol.REPARTIDOR) {
            pedido.setRepartidor(personal);
        } else {
            pedido.setMarcadoPorRespaldo(true);
        }
        pedido.setEstado(EstadoPedido.EN_CAMINO);
        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.CAMBIO_ESTADO, anterior, EstadoPedido.EN_CAMINO,
                respaldo(personal) + (pedido.isPagado()
                        ? "Salió a reparto (ya pagado)"
                        : "Salió a reparto. Cobra S/ " + pedido.getTotal() + " en efectivo"
                                + (pedido.getVuelto() != null ? ", lleva S/ " + pedido.getVuelto() + " de vuelto" : "")),
                personal);
        return pedido;
    }

    // Entregar = el producto cambia de manos, y ahí se paga.
    //  - Recojo sin pagar: atención cobra en el mismo paso ("Cobrar y entregar"); el dinero entra a su caja
    //  - Delivery en efectivo: el repartidor cobró en la puerta; queda "por rendir" hasta que atención lo recibe
    //  - Ya pagado con Yape: solo se entrega
    @Transactional
    public Pedido entregar(Long id, PagoRequest pago, String username) {
        Usuario personal = buscarPersonal(username);
        Pedido pedido = buscarPorId(id);
        validarSalto(pedido, EstadoPedido.ENTREGADO);
        EstadoPedido anterior = pedido.getEstado();
        LocalDateTime ahora = LocalDateTime.now(ZONA_LIMA);

        if (pedido.getTipoEntrega() == TipoEntrega.RECOJO) {
            if (personal.getRol() == Rol.REPARTIDOR) {
                throw new AccesoDenegadoException("Los pedidos de recojo los entrega atención");
            }
            if (!pedido.isPagado()) {
                if (pago == null || pago.getMetodoPago() == null) {
                    throw new ReglaNegocioException("Cobra antes de entregar: indica cómo pagó el cliente");
                }
                pedido.setMetodoPago(pago.getMetodoPago());
                pedido.setPagaCon(null);
                validarPagaCon(pago.getMetodoPago(), pago.getPagaCon(), pedido);
                pedido.setPagado(true);
                pedido.setPagadoEn(ahora);
                pedido.setCobradoPor(personal);
                historialService.registrar(pedido, TipoEvento.PAGO, null, null,
                        "Cobrado en caja: " + nombreMetodo(pedido.getMetodoPago()) + textoVuelto(pedido), personal);
            }
        } else if (personal.getRol() != Rol.REPARTIDOR) {
            pedido.setMarcadoPorRespaldo(true);
        }
        if (pedido.getTipoEntrega() == TipoEntrega.DELIVERY && !pedido.isPagado()) {
            // Delivery en efectivo: el método ya se definió al hacer el pedido
            pedido.setMetodoPago(MetodoPago.EFECTIVO);
            pedido.setPagado(true);
            pedido.setPagadoEn(ahora);
            pedido.setPorRendir(true);
            if (pedido.getRepartidor() == null && personal.getRol() == Rol.REPARTIDOR) {
                pedido.setRepartidor(personal);
            }
            historialService.registrar(pedido, TipoEvento.PAGO, null, null,
                    respaldo(personal) + "El repartidor cobró S/ " + pedido.getTotal() + " en efectivo" + textoVuelto(pedido)
                            + ". Pendiente de entregar a atención", personal);
        }

        pedido.setEstado(EstadoPedido.ENTREGADO);
        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.CAMBIO_ESTADO, anterior, EstadoPedido.ENTREGADO,
                (pedido.getTipoEntrega() == TipoEntrega.DELIVERY ? respaldo(personal) : "") + "Entregado al cliente", personal);
        return pedido;
    }

    // Repartidor: "No se pudo entregar" (cliente ausente, dirección errada). El pedido se cancela con el motivo
    @Transactional
    public Pedido noEntregado(Long id, String motivo, String username) {
        Usuario personal = buscarPersonal(username);
        Pedido pedido = buscarPorId(id);
        if (pedido.getEstado() != EstadoPedido.EN_CAMINO) {
            throw new ReglaNegocioException("Solo se marca \"no se pudo entregar\" en un pedido que está en camino");
        }
        if (personal.getRol() != Rol.REPARTIDOR) {
            pedido.setMarcadoPorRespaldo(true);
        }
        String descripcion = respaldo(personal) + cancelar(pedido, "No se pudo entregar: " + motivo.trim());
        pedido.setEstado(EstadoPedido.CANCELADO);
        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.CAMBIO_ESTADO, EstadoPedido.EN_CAMINO, EstadoPedido.CANCELADO,
                descripcion, personal);
        return pedido;
    }

    // Atención recibe el efectivo que trae el repartidor ("Recibí S/ X"). Desde aquí el dinero es de su caja
    @Transactional
    public Pedido recibirEfectivo(Long id, String username) {
        Usuario personal = buscarPersonal(username);
        if (personal.getRol() != Rol.ATENCION && personal.getRol() != Rol.ADMIN) {
            throw new AccesoDenegadoException("El efectivo del repartidor lo recibe atención");
        }
        Pedido pedido = buscarPorId(id);
        if (!pedido.isPorRendir()) {
            throw new ReglaNegocioException("Este pedido no tiene efectivo pendiente de recibir");
        }
        pedido.setPorRendir(false);
        pedido.setCobradoPor(personal);
        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.PAGO, null, null,
                "Atención recibió S/ " + pedido.getTotal() + " del repartidor", personal);
        return pedido;
    }

    private static void validarSalto(Pedido pedido, EstadoPedido nuevo) {
        if (!pedido.getEstadosSiguientes().contains(nuevo)) {
            throw new ReglaNegocioException("No se puede pasar de " + pedido.getEstado() + " a " + nuevo
                    + ". Estados permitidos: " + pedido.getEstadosSiguientes());
        }
    }

    // Guarda el motivo y avisa si hay que devolver un pago con Yape
    private static String cancelar(Pedido pedido, String motivo) {
        pedido.setMotivoCancelacion(motivo.length() > 200 ? motivo.substring(0, 200) : motivo);
        if (pedido.isPagoEnLinea()) {
            return "Cancelado (pagado con Yape, operación " + pedido.getReferenciaPago()
                    + ": devolver el pago al cliente): " + pedido.getMotivoCancelacion();
        }
        return "Cancelado: " + pedido.getMotivoCancelacion();
    }

    // Si no lo marca el repartidor, queda dicho en el historial
    private static String respaldo(Usuario personal) {
        return personal.getRol() == Rol.REPARTIDOR ? "" : "[Marcado por " + personal.getNombre() + " en lugar del repartidor] ";
    }

    private static String textoVuelto(Pedido pedido) {
        return pedido.getVuelto() != null ? " (pagó con S/ " + pedido.getPagaCon() + ", vuelto S/ " + pedido.getVuelto() + ")" : "";
    }

    private static String ultimos3(String celular) {
        return celular != null && celular.length() >= 3 ? celular.substring(celular.length() - 3) : "";
    }

    // RN-15: solo la cocina marca que terminó su parte (desde su tablet). Atención no puede marcar por ella:
    // así el estado refleja lo que pasó de verdad y el tiempo de cocina del reporte es confiable
    @Transactional
    public Pedido marcarCocinaLista(Long id, String username) {
        Usuario personal = buscarPersonal(username);
        if (personal.getRol() != Rol.COCINA && personal.getRol() != Rol.ADMIN) {
            throw new AccesoDenegadoException("Solo la cocina marca que terminó su parte");
        }
        Pedido pedido = buscarPorId(id);
        if (!pedido.isLlevaCocina()) {
            throw new ReglaNegocioException("Este pedido no tiene nada que preparar en cocina");
        }
        if (pedido.isCocinaLista()) {
            throw new ReglaNegocioException("La cocina ya marcó este pedido como listo");
        }
        if (pedido.getEstado() != EstadoPedido.EN_PREPARACION) {
            throw new ReglaNegocioException("La cocina solo marca pedidos que están en preparación");
        }
        pedido.setCocinaLista(true);
        pedido = pedidoRepository.save(pedido);
        historialService.registrar(pedido, TipoEvento.COCINA_LISTA, null, null,
                "La cocina terminó su parte", personal);
        return pedido;
    }

    // ===================== VALIDACIONES DEL PEDIDO =====================

    private LocalTime validarHoraSolicitada(LocalTime solicitada, LocalTime ahora) {
        if (solicitada == null) {
            return ahora; // lo antes posible
        }
        if (solicitada.isBefore(ahora)) {
            throw new ReglaNegocioException("La hora solicitada (" + solicitada + ") ya pasó");
        }
        return solicitada;
    }

    private ZonaEntrega validarDatosEntrega(PedidoRequest request, Pedido pedido) {
        if (request.getTipoEntrega() == TipoEntrega.RECOJO) {
            return null; // en recojo se ignoran dirección y zona
        }
        if (esVacio(request.getDireccion())) {
            throw new ReglaNegocioException("Para delivery la dirección es obligatoria");
        }
        if (esVacio(request.getReferencia())) {
            throw new ReglaNegocioException("Para delivery la referencia es obligatoria");
        }
        if (request.getZonaId() == null) {
            throw new ReglaNegocioException("Para delivery debe elegir una zona");
        }
        ZonaEntrega zona = zonaRepository.findById(request.getZonaId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Zona no encontrada con id " + request.getZonaId()));
        if (!zona.isActiva()) {
            throw new ReglaNegocioException("Por ahora no hacemos delivery a " + zona.getNombre());
        }
        pedido.setDireccion(request.getDireccion().trim());
        pedido.setReferencia(request.getReferencia().trim());
        pedido.setZona(zona);
        return zona;
    }

    private DetallePedido armarDetalle(ItemPedidoRequest item, LocalTime hora, TipoEntrega tipoEntrega) {
        Producto producto = productoRepository.findById(item.getProductoId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Producto no encontrado con id " + item.getProductoId()));

        if (!producto.isActivo()) {
            throw new ReglaNegocioException("El producto " + producto.getNombre() + " no está disponible");
        }
        validarHorarioProducto(producto, hora);

        // RN-07
        if (tipoEntrega == TipoEntrega.DELIVERY && !producto.isAptoDelivery()) {
            throw new ReglaNegocioException("El producto " + producto.getNombre() + " no está disponible para delivery");
        }

        DetallePedido detalle = new DetallePedido();
        detalle.setProducto(producto);
        detalle.setNombreProducto(producto.getNombre());
        detalle.setPrecioUnitario(producto.getPrecio());
        detalle.setCantidad(item.getCantidad());
        detalle.setSabores(validarSabores(producto, lista(item.getSaborIds())));
        procesarToppings(producto, lista(item.getToppingIds()), detalle);
        detalle.setOpciones(validarOpciones(producto, lista(item.getOpcionIds())));

        BigDecimal precioConExtras = producto.getPrecio().add(detalle.getCostoExtras());
        detalle.setSubtotal(precioConExtras.multiply(BigDecimal.valueOf(item.getCantidad())));
        return detalle;
    }

    // RN-01 y RN-09: dentro del horario del producto y no en los últimos 15 minutos
    private void validarHorarioProducto(Producto producto, LocalTime hora) {
        LocalTime ultimoPedido = producto.getHoraFin().minusMinutes(MINUTOS_CORTE);
        if (hora.isBefore(producto.getHoraInicio()) || hora.isAfter(ultimoPedido)) {
            throw new ReglaNegocioException(producto.getNombre() + " se vende de " + producto.getHoraInicio()
                    + " a " + producto.getHoraFin() + " (último pedido " + ultimoPedido + ")");
        }
    }

    // RN-02: cantidad de sabores entre el mínimo y el máximo del producto, y que no estén agotados
    private String validarSabores(Producto producto, List<Long> saborIds) {
        int maximo = producto.getCantidadSabores();
        int minimo = Math.min(producto.getSaboresMinimos(), maximo);
        int elegidos = saborIds.size();

        if (maximo == 0 && elegidos > 0) {
            throw new ReglaNegocioException(producto.getNombre() + " no lleva sabores de helado");
        }
        if (elegidos < minimo || elegidos > maximo) {
            String rango = minimo == maximo ? String.valueOf(maximo) : "de " + minimo + " a " + maximo;
            throw new ReglaNegocioException(producto.getNombre() + " lleva " + rango
                    + " sabor(es) y elegiste " + elegidos);
        }

        List<String> nombres = new ArrayList<>();
        for (Long id : saborIds) {
            Sabor sabor = saborRepository.findById(id)
                    .orElseThrow(() -> new RecursoNoEncontradoException("Sabor no encontrado con id " + id));
            if (!sabor.isDisponible()) {
                throw new ReglaNegocioException("El sabor " + sabor.getNombre() + " está agotado");
            }
            nombres.add(sabor.getNombre());
        }
        return nombres.isEmpty() ? null : String.join(", ", nombres);
    }

    // RN-02 y RN-03: los toppings incluidos son gratis; los que pasan del límite son extra (S/ 3 c/u)
    private void procesarToppings(Producto producto, List<Long> toppingIds, DetallePedido detalle) {
        if (toppingIds.isEmpty()) {
            return;
        }
        boolean llevaToppings = producto.getToppingsLiquidos() + producto.getToppingsSolidos() > 0;
        if (!llevaToppings) {
            throw new ReglaNegocioException(producto.getNombre() + " no lleva toppings");
        }

        int liquidos = 0;
        int solidos = 0;
        BigDecimal extras = BigDecimal.ZERO;
        List<String> nombres = new ArrayList<>();

        for (Long id : toppingIds) {
            Topping topping = toppingRepository.findById(id)
                    .orElseThrow(() -> new RecursoNoEncontradoException("Topping no encontrado con id " + id));
            if (!topping.isDisponible()) {
                throw new ReglaNegocioException("El topping " + topping.getNombre() + " está agotado");
            }

            boolean esExtra;
            if (topping.getTipo() == TipoTopping.LIQUIDO) {
                liquidos++;
                esExtra = liquidos > producto.getToppingsLiquidos();
            } else {
                solidos++;
                esExtra = solidos > producto.getToppingsSolidos();
            }

            if (esExtra) {
                extras = extras.add(topping.getPrecioExtra());
                nombres.add(topping.getNombre() + " (extra)");
            } else {
                nombres.add(topping.getNombre());
            }
        }
        detalle.setToppings(String.join(", ", nombres));
        detalle.setCostoExtras(extras);
    }

    // RN-04: las opciones deben ser del producto, estar disponibles y cumplir obligatorio/maxElegir por grupo
    private String validarOpciones(Producto producto, List<Long> opcionIds) {
        List<Opcion> opcionesDelProducto = opcionRepository.findByProductoIdOrderByGrupoAscNombreAsc(producto.getId());

        Map<Long, Opcion> porId = new HashMap<>();
        Map<String, Opcion> configPorGrupo = new LinkedHashMap<>();
        for (Opcion opcion : opcionesDelProducto) {
            porId.put(opcion.getId(), opcion);
            configPorGrupo.putIfAbsent(opcion.getGrupo().toLowerCase(), opcion);
        }

        Map<String, Integer> elegidasPorGrupo = new HashMap<>();
        Set<Long> vistas = new HashSet<>();
        List<String> nombres = new ArrayList<>();

        for (Long id : opcionIds) {
            if (!vistas.add(id)) {
                throw new ReglaNegocioException("Elegiste la misma opción dos veces en " + producto.getNombre());
            }
            Opcion opcion = porId.get(id);
            if (opcion == null) {
                throw new ReglaNegocioException("La opción con id " + id + " no pertenece a " + producto.getNombre());
            }
            if (!opcion.isDisponible()) {
                throw new ReglaNegocioException("La opción " + opcion.getNombre() + " está agotada");
            }
            elegidasPorGrupo.merge(opcion.getGrupo().toLowerCase(), 1, Integer::sum);
            nombres.add(opcion.getGrupo() + ": " + opcion.getNombre());
        }

        for (Map.Entry<String, Opcion> entrada : configPorGrupo.entrySet()) {
            Opcion config = entrada.getValue();
            int elegidas = elegidasPorGrupo.getOrDefault(entrada.getKey(), 0);

            if (config.isObligatorio() && elegidas != config.getMaxElegir()) {
                throw new ReglaNegocioException("En " + producto.getNombre() + " debes elegir "
                        + config.getMaxElegir() + " opción(es) de " + config.getGrupo());
            }
            if (!config.isObligatorio() && elegidas > config.getMaxElegir()) {
                throw new ReglaNegocioException("En " + producto.getNombre() + " puedes elegir hasta "
                        + config.getMaxElegir() + " opción(es) de " + config.getGrupo());
            }
        }
        return nombres.isEmpty() ? null : String.join(" | ", nombres);
    }

    // ===================== COMPROBANTE =====================

    // Boleta: DNI opcional (obligatorio desde S/ 700). Factura: RUC de 11 dígitos y razón social
    private void validarComprobante(TipoComprobante tipoPedido, String documentoPedido, String razonSocial, Pedido pedido) {
        TipoComprobante tipo = tipoPedido == null ? TipoComprobante.BOLETA : tipoPedido;
        String documento = esVacio(documentoPedido) ? null : documentoPedido.trim();

        if (tipo == TipoComprobante.FACTURA) {
            if (documento == null || !documento.matches("(10|15|17|20)\\d{9}")) {
                throw new ReglaNegocioException("Para factura el RUC debe tener 11 dígitos y empezar con 10, 15, 17 o 20");
            }
            if (esVacio(razonSocial)) {
                throw new ReglaNegocioException("Para factura la razón social es obligatoria");
            }
            pedido.setRazonSocial(razonSocial.trim());
        } else {
            if (documento != null && !documento.matches("\\d{8}")) {
                throw new ReglaNegocioException("El DNI debe tener 8 dígitos");
            }
            if (documento == null && pedido.getTotal().compareTo(MONTO_BOLETA_CON_DNI) >= 0) {
                throw new ReglaNegocioException("Para boletas desde S/ 700 el DNI es obligatorio");
            }
        }
        pedido.setTipoComprobante(tipo);
        pedido.setDocumento(documento);
    }

    // ===================== TIEMPO ESTIMADO =====================

    // Lo que más demora en prepararse marca el tiempo (los productos se preparan a la vez).
    // Ej.: helado 5 min; hamburguesa 20 min; delivery +25 min de traslado
    private int calcularMinutosEstimados(Pedido pedido) {
        int preparacion = 0;
        int unidades = 0;
        for (DetallePedido detalle : pedido.getDetalles()) {
            int minutos = detalle.getProducto().getCategoria().getMinutosPreparacion();
            preparacion = Math.max(preparacion, minutos > 0 ? minutos : MINUTOS_PREPARACION_DEFECTO);
            unidades += detalle.getCantidad();
        }
        if (unidades >= UNIDADES_PEDIDO_GRANDE) {
            preparacion += MINUTOS_PEDIDO_GRANDE;
        }
        return pedido.getTipoEntrega() == TipoEntrega.DELIVERY
                ? preparacion + MINUTOS_TRASLADO_DELIVERY
                : preparacion;
    }

    // ===================== PROMOCIÓN =====================

    // RN-13: de todas las promociones que valen hoy, se aplica la que más ahorra (una sola)
    private void aplicarMejorPromocion(Pedido pedido) {
        BigDecimal mejorDescuento = BigDecimal.ZERO;
        Promocion mejorPromocion = null;

        for (Promocion promocion : promocionService.listarVigentes()) {
            BigDecimal descuento = calcularDescuento(promocion, pedido);
            if (descuento.compareTo(mejorDescuento) > 0) {
                mejorDescuento = descuento;
                mejorPromocion = promocion;
            }
        }
        pedido.setDescuento(mejorDescuento.setScale(2, RoundingMode.HALF_UP));
        pedido.setPromocion(mejorPromocion);
    }

    private BigDecimal calcularDescuento(Promocion promocion, Pedido pedido) {
        // Las promociones "solo en tienda" se muestran en la web pero solo valen en las ventas del mostrador
        if (promocion.isSoloEnTienda() && pedido.getCanal() != Canal.LOCAL) {
            return BigDecimal.ZERO;
        }

        // Sin producto ni categoría: % sobre todo el pedido
        if (promocion.getProducto() == null && promocion.getCategoria() == null) {
            return promocion.getTipo() == TipoPromocion.PORCENTAJE
                    ? pedido.getSubtotal().multiply(promocion.getValor()).divide(CIEN, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;
        }

        // Detalles a los que aplica (por producto o por categoría). Se descuenta sobre el precio base, sin extras
        List<DetallePedido> aplicables = pedido.getDetalles().stream()
                .filter(detalle -> aplicaA(promocion, detalle.getProducto()))
                .toList();
        if (aplicables.isEmpty()) {
            return BigDecimal.ZERO;
        }

        return switch (promocion.getTipo()) {
            case PORCENTAJE -> {
                BigDecimal base = BigDecimal.ZERO;
                for (DetallePedido detalle : aplicables) {
                    base = base.add(detalle.getPrecioUnitario().multiply(BigDecimal.valueOf(detalle.getCantidad())));
                }
                yield base.multiply(promocion.getValor()).divide(CIEN, 2, RoundingMode.HALF_UP);
            }
            case PRECIO_FIJO -> {
                BigDecimal ahorro = BigDecimal.ZERO;
                for (DetallePedido detalle : aplicables) {
                    BigDecimal ahorroUnitario = detalle.getPrecioUnitario().subtract(promocion.getValor());
                    if (ahorroUnitario.compareTo(BigDecimal.ZERO) > 0) {
                        ahorro = ahorro.add(ahorroUnitario.multiply(BigDecimal.valueOf(detalle.getCantidad())));
                    }
                }
                yield ahorro;
            }
            case CANTIDAD -> {
                // Ej. 2 litros por S/ 60: por cada grupo completo de 2 se ahorra (2 x S/ 45) - S/ 60 = S/ 30
                int unidades = aplicables.stream().mapToInt(DetallePedido::getCantidad).sum();
                int grupos = unidades / promocion.getCantidad();
                BigDecimal precioGrupoNormal = aplicables.get(0).getPrecioUnitario()
                        .multiply(BigDecimal.valueOf(promocion.getCantidad()));
                BigDecimal ahorroPorGrupo = precioGrupoNormal.subtract(promocion.getValor());
                yield ahorroPorGrupo.compareTo(BigDecimal.ZERO) > 0
                        ? ahorroPorGrupo.multiply(BigDecimal.valueOf(grupos))
                        : BigDecimal.ZERO;
            }
        };
    }

    private boolean aplicaA(Promocion promocion, Producto producto) {
        if (promocion.getProducto() != null) {
            return promocion.getProducto().getId().equals(producto.getId());
        }
        return promocion.getCategoria() != null
                && promocion.getCategoria().getId().equals(producto.getCategoria().getId());
    }

    // ===================== APOYO =====================

    private Usuario buscarCliente(String username) {
        return usuarioRepository.findByUsernameIgnoreCase(username)
                .filter(u -> u.getRol() == Rol.CLIENTE && u.isActivo())
                .orElseThrow(() -> new RecursoNoEncontradoException("Cliente no encontrado: " + username));
    }

    // Personal del local con sesión (atención, cocina, reparto o admin)
    private Usuario buscarPersonal(String username) {
        return usuarioRepository.findByUsernameIgnoreCase(username)
                .filter(u -> u.isActivo() && u.getRol() != Rol.CLIENTE)
                .orElseThrow(() -> new AccesoDenegadoException("Tu cuenta no puede hacer esta acción"));
    }

    private static String nombreMetodo(MetodoPago metodo) {
        if (metodo == null) {
            return "sin método";
        }
        return switch (metodo) {
            case EFECTIVO -> "Efectivo";
            case YAPE -> "Yape";
            case PLIN -> "Plin";
            case TARJETA -> "Tarjeta";
        };
    }

    private static String nombreEstado(EstadoPedido estado) {
        return switch (estado) {
            case RECIBIDO -> "Recibido";
            case EN_PREPARACION -> "En preparación";
            case LISTO -> "Listo";
            case EN_CAMINO -> "En camino";
            case ENTREGADO -> "Entregado";
            case CANCELADO -> "Cancelado";
        };
    }

    // RN-14: código aleatorio y único (ej. "K7M2QX9P")
    private String generarCodigoUnico() {
        String codigo;
        do {
            StringBuilder sb = new StringBuilder(LARGO_CODIGO);
            for (int i = 0; i < LARGO_CODIGO; i++) {
                sb.append(CARACTERES_CODIGO.charAt(random.nextInt(CARACTERES_CODIGO.length())));
            }
            codigo = sb.toString();
        } while (pedidoRepository.existsByCodigoSeguimiento(codigo));
        return codigo;
    }

    private static <T> List<T> lista(List<T> valores) {
        return valores == null ? List.of() : valores;
    }

    private static boolean esVacio(String texto) {
        return texto == null || texto.isBlank();
    }
}
