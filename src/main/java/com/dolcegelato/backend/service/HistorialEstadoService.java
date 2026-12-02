package com.dolcegelato.backend.service;

import com.dolcegelato.backend.dto.TiemposAtencion;
import com.dolcegelato.backend.exception.RecursoNoEncontradoException;
import com.dolcegelato.backend.model.*;
import com.dolcegelato.backend.repository.HistorialEstadoRepository;
import com.dolcegelato.backend.repository.PedidoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Historial de estados: quién hizo cada cambio y a qué hora (RN-16)
@Service
@RequiredArgsConstructor
public class HistorialEstadoService {

    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");
    private static final int LARGO_DESCRIPCION = 200;
    private static final int LARGO_NOMBRE = 80;

    private final HistorialEstadoRepository historialRepository;
    private final PedidoRepository pedidoRepository;

    // usuario null = lo hizo el cliente desde la web
    public HistorialEstado registrar(Pedido pedido, TipoEvento tipo, EstadoPedido anterior, EstadoPedido nuevo,
                                     String descripcion, Usuario usuario) {
        HistorialEstado evento = new HistorialEstado();
        evento.setPedido(pedido);
        evento.setTipo(tipo);
        evento.setEstadoAnterior(anterior);
        evento.setEstadoNuevo(nuevo);
        evento.setDescripcion(recortar(descripcion, LARGO_DESCRIPCION));
        evento.setUsuario(usuario);
        evento.setRealizadoPor(recortar(quienLoHizo(pedido, usuario), LARGO_NOMBRE));
        evento.setFecha(LocalDateTime.now(ZONA_LIMA));
        return historialRepository.save(evento);
    }

    // Línea de tiempo de un pedido
    public List<HistorialEstado> listarPorPedido(Long pedidoId) {
        if (!pedidoRepository.existsById(pedidoId)) {
            throw new RecursoNoEncontradoException("Pedido no encontrado con id " + pedidoId);
        }
        return historialRepository.findByPedidoIdOrderByFechaAscIdAsc(pedidoId);
    }

    // Admin: todos los eventos de los pedidos creados en el rango
    public List<HistorialEstado> listar(LocalDate desde, LocalDate hasta) {
        RangoFechas rango = RangoFechas.de(desde, hasta, LocalDate.now(ZONA_LIMA));
        return historialRepository.listarDePedidosEntre(rango.inicio(), rango.fin());
    }

    // Tiempos promedio de atención de los pedidos creados en el rango
    public TiemposAtencion tiempos(LocalDateTime inicio, LocalDateTime fin) {
        Map<Long, LocalDateTime> creado = new HashMap<>();
        Map<Long, LocalDateTime> enPreparacion = new HashMap<>();
        Map<Long, LocalDateTime> cocinaLista = new HashMap<>();
        Map<Long, LocalDateTime> listo = new HashMap<>();
        Map<Long, LocalDateTime> enCamino = new HashMap<>();
        Map<Long, LocalDateTime> entregado = new HashMap<>();

        for (HistorialEstado evento : historialRepository.listarDePedidosEntre(inicio, fin)) {
            Long id = evento.getPedido().getId();
            LocalDateTime fecha = evento.getFecha();
            EstadoPedido estado = evento.getEstadoNuevo();

            if (evento.getTipo() == TipoEvento.COCINA_LISTA) {
                cocinaLista.putIfAbsent(id, fecha);
                continue;
            }
            if (evento.getTipo() == TipoEvento.CREADO) {
                creado.putIfAbsent(id, fecha);
            }
            if (estado == null || evento.getTipo() == TipoEvento.PAGO) {
                continue;
            }
            switch (estado) {
                case EN_PREPARACION -> enPreparacion.putIfAbsent(id, fecha);
                case LISTO -> listo.putIfAbsent(id, fecha);
                case EN_CAMINO -> enCamino.putIfAbsent(id, fecha);
                case ENTREGADO -> entregado.putIfAbsent(id, fecha);
                default -> { }
            }
        }

        int medidos = (int) listo.keySet().stream().filter(creado::containsKey).count();
        return new TiemposAtencion(promedio(creado, listo), promedio(enPreparacion, cocinaLista),
                promedio(enCamino, entregado), medidos);
    }

    // Promedio en minutos entre el inicio y el fin de cada pedido que tiene los dos
    private static Integer promedio(Map<Long, LocalDateTime> inicios, Map<Long, LocalDateTime> fines) {
        long suma = 0;
        int cantidad = 0;
        for (Map.Entry<Long, LocalDateTime> fin : fines.entrySet()) {
            LocalDateTime inicio = inicios.get(fin.getKey());
            if (inicio != null && !fin.getValue().isBefore(inicio)) {
                suma += Duration.between(inicio, fin.getValue()).toMinutes();
                cantidad++;
            }
        }
        return cantidad == 0 ? null : (int) Math.round((double) suma / cantidad);
    }

    private static String quienLoHizo(Pedido pedido, Usuario usuario) {
        if (usuario != null) {
            return usuario.getNombre();
        }
        if (pedido.getCliente() != null) {
            return "Cliente: " + pedido.getCliente().getNombre();
        }
        return "Cliente (web)";
    }

    private static String recortar(String texto, int largo) {
        return texto.length() > largo ? texto.substring(0, largo) : texto;
    }
}
