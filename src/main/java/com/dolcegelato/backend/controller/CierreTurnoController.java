package com.dolcegelato.backend.controller;

import com.dolcegelato.backend.dto.CierreTurnoRequest;
import com.dolcegelato.backend.dto.ResumenTurno;
import com.dolcegelato.backend.model.CierreTurno;
import com.dolcegelato.backend.service.CierreTurnoService;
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

// Cierre de turno: los cierres no se editan ni se borran (son el registro de la caja)
@RestController
@RequestMapping("/api/cierres-turno")
@RequiredArgsConstructor
public class CierreTurnoController {

    private final CierreTurnoService cierreService;

    // Atención: lo que el sistema espera encontrar en caja (la cuenta sale del JWT)
    @GetMapping("/resumen")
    public ResponseEntity<ResumenTurno> resumen(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(cierreService.resumen(jwt.getSubject()));
    }

    // Atención: cierra el turno con lo que contó
    @PostMapping
    public ResponseEntity<CierreTurno> cerrar(@Valid @RequestBody CierreTurnoRequest request,
                                              @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cierreService.cerrar(request, jwt.getSubject()));
    }

    // Admin: cierres de un rango. Ej: ?desde=2026-11-01&hasta=2026-11-30
    @GetMapping
    public ResponseEntity<List<CierreTurno>> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return ResponseEntity.ok(cierreService.listar(desde, hasta));
    }

    @GetMapping("/{id}")
    public ResponseEntity<CierreTurno> buscar(@PathVariable Long id) {
        return ResponseEntity.ok(cierreService.buscarPorId(id));
    }
}
