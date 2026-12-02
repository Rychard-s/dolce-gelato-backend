package com.dolcegelato.backend.service;

import com.dolcegelato.backend.exception.ReglaNegocioException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;

// Pasarela Yape en MODO PRUEBA: no mueve dinero real.
// Responde igual que una pasarela real, con códigos de prueba (como las "tarjetas de prueba"):
//   123456 -> pago aprobado
//   111111 -> código vencido (en Yape el código dura 2 minutos)
//   222222 -> código ya utilizado en otra compra
//   cualquier otro -> código incorrecto
// Regla real de Yape: máximo S/ 500 por compra en internet
@Service
public class SimuladorYape implements PasarelaYape {

    public static final String CODIGO_APROBADO = "123456";
    private static final BigDecimal LIMITE_YAPE_INTERNET = new BigDecimal("500");
    private static final String CARACTERES = "0123456789";

    private final SecureRandom random = new SecureRandom();

    @Override
    public String cobrar(BigDecimal monto, String celular, String codigoAprobacion, String descripcion) {
        if (celular == null || !celular.matches("9\\d{8}")) {
            throw new ReglaNegocioException("El celular de Yape debe tener 9 dígitos y empezar con 9");
        }
        if (codigoAprobacion == null || !codigoAprobacion.matches("\\d{6}")) {
            throw new ReglaNegocioException("El código de aprobación de Yape tiene 6 dígitos");
        }
        if (monto.compareTo(LIMITE_YAPE_INTERNET) > 0) {
            throw new ReglaNegocioException("Yape permite pagar hasta S/ 500 por compra en internet. Elige otra forma de pago");
        }
        switch (codigoAprobacion) {
            case CODIGO_APROBADO -> {
                // Número de operación, como el que muestra Yape en el comprobante
                StringBuilder operacion = new StringBuilder("SIM-");
                for (int i = 0; i < 8; i++) {
                    operacion.append(CARACTERES.charAt(random.nextInt(CARACTERES.length())));
                }
                return operacion.toString();
            }
            case "111111" -> throw new ReglaNegocioException(
                    "El código de aprobación venció (dura 2 minutos). Genera uno nuevo en tu app Yape");
            case "222222" -> throw new ReglaNegocioException(
                    "Ese código de aprobación ya se usó en otra compra. Genera uno nuevo en tu app Yape");
            default -> throw new ReglaNegocioException(
                    "Código de aprobación incorrecto. Revisa que sea el de tu app Yape y no tu clave");
        }
    }

    @Override
    public String nombre() {
        return "Yape (simulado)";
    }
}
