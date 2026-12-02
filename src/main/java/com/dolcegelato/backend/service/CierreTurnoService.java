package com.dolcegelato.backend.service;

import com.dolcegelato.backend.dto.CierreTurnoRequest;
import com.dolcegelato.backend.dto.ResumenTurno;
import com.dolcegelato.backend.exception.AccesoDenegadoException;
import com.dolcegelato.backend.exception.RecursoNoEncontradoException;
import com.dolcegelato.backend.exception.ReglaNegocioException;
import com.dolcegelato.backend.model.*;
import com.dolcegelato.backend.repository.CierreTurnoRepository;
import com.dolcegelato.backend.repository.PedidoRepository;
import com.dolcegelato.backend.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

// Cierre de turno (RN-17): al cambiar de turno, la cuenta de atención cuadra lo que cobró.
// Esperado = lo que registró el sistema. Contado = lo que hay en caja, en el celular del negocio y en el POS
@Service
@RequiredArgsConstructor
public class CierreTurnoService {

    private static final ZoneId ZONA_LIMA = ZoneId.of("America/Lima");

    private final CierreTurnoRepository cierreRepository;
    private final PedidoRepository pedidoRepository;
    private final UsuarioRepository usuarioRepository;

    // Lo que debería haber antes de cerrar (no guarda nada)
    public ResumenTurno resumen(String username) {
        Usuario cuenta = buscarPersonal(username);
        List<Pedido> cobros = pedidoRepository.cobrosSinCierre(cuenta.getId(), EstadoPedido.CANCELADO);
        Totales totales = sumar(cobros);
        return new ResumenTurno(cuenta.getNombre(), primerCobro(cobros), cobros.size(),
                totales.efectivo(), totales.yapePlin(), totales.tarjeta(), totales.total(), porRendir());
    }

    @Transactional
    public CierreTurno cerrar(CierreTurnoRequest request, String username) {
        Usuario cuenta = buscarPersonal(username);
        List<Pedido> cobros = pedidoRepository.cobrosSinCierre(cuenta.getId(), EstadoPedido.CANCELADO);
        if (cobros.isEmpty()) {
            throw new ReglaNegocioException("No hay cobros pendientes de cierre en esta cuenta");
        }
        Totales totales = sumar(cobros);
        LocalDateTime ahora = LocalDateTime.now(ZONA_LIMA);

        CierreTurno cierre = new CierreTurno();
        cierre.setUsuario(cuenta);
        cierre.setNombreUsuario(cuenta.getNombre());
        LocalDateTime desde = primerCobro(cobros);
        cierre.setDesde(desde != null ? desde : ahora);
        cierre.setCerradoEn(ahora);
        cierre.setPedidos(cobros.size());
        cierre.setEsperadoEfectivo(totales.efectivo());
        cierre.setEsperadoYapePlin(totales.yapePlin());
        cierre.setEsperadoTarjeta(totales.tarjeta());
        cierre.setContadoEfectivo(dosDecimales(request.getContadoEfectivo()));
        cierre.setContadoYapePlin(dosDecimales(request.getContadoYapePlin()));
        cierre.setContadoTarjeta(dosDecimales(request.getContadoTarjeta()));
        cierre.setPendientesPorRendir(porRendir().size());
        cierre.setObservacion(request.getObservacion() == null || request.getObservacion().isBlank()
                ? null : request.getObservacion().trim());
        cierre = cierreRepository.save(cierre);

        // Los cobros quedan rendidos: el siguiente turno empieza de cero
        for (Pedido pedido : cobros) {
            pedido.setCierre(cierre);
        }
        pedidoRepository.saveAll(cobros);
        return cierre;
    }

    // Admin: cierres de un rango de fechas
    public List<CierreTurno> listar(LocalDate desde, LocalDate hasta) {
        RangoFechas rango = RangoFechas.de(desde, hasta, LocalDate.now(ZONA_LIMA));
        return cierreRepository.findByCerradoEnGreaterThanEqualAndCerradoEnLessThanOrderByCerradoEnDesc(
                rango.inicio(), rango.fin());
    }

    public CierreTurno buscarPorId(Long id) {
        return cierreRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Cierre de turno no encontrado con id " + id));
    }

    // ===================== APOYO =====================

    private record Totales(BigDecimal efectivo, BigDecimal yapePlin, BigDecimal tarjeta) {
        BigDecimal total() {
            return efectivo.add(yapePlin).add(tarjeta);
        }
    }

    private static Totales sumar(List<Pedido> cobros) {
        BigDecimal efectivo = BigDecimal.ZERO;
        BigDecimal yapePlin = BigDecimal.ZERO;
        BigDecimal tarjeta = BigDecimal.ZERO;
        for (Pedido pedido : cobros) {
            if (pedido.getMetodoPago() == null) {
                continue;
            }
            switch (pedido.getMetodoPago()) {
                case EFECTIVO -> efectivo = efectivo.add(pedido.getTotal());
                case YAPE, PLIN -> yapePlin = yapePlin.add(pedido.getTotal());
                case TARJETA -> tarjeta = tarjeta.add(pedido.getTotal());
            }
        }
        return new Totales(dosDecimales(efectivo), dosDecimales(yapePlin), dosDecimales(tarjeta));
    }

    private List<Pedido> porRendir() {
        return pedidoRepository.findByPorRendirTrueOrderByPagadoEnAsc();
    }

    private static LocalDateTime primerCobro(List<Pedido> cobros) {
        return cobros.isEmpty() ? null : cobros.get(0).getPagadoEn();
    }

    private Usuario buscarPersonal(String username) {
        return usuarioRepository.findByUsernameIgnoreCase(username)
                .filter(u -> u.isActivo() && (u.getRol() == Rol.ATENCION || u.getRol() == Rol.ADMIN))
                .orElseThrow(() -> new AccesoDenegadoException("Solo las cuentas de atención pueden cerrar turno"));
    }

    private static BigDecimal dosDecimales(BigDecimal monto) {
        return monto.setScale(2, RoundingMode.HALF_UP);
    }
}
