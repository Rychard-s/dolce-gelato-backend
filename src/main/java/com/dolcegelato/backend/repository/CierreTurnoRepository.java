package com.dolcegelato.backend.repository;

import com.dolcegelato.backend.model.CierreTurno;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface CierreTurnoRepository extends JpaRepository<CierreTurno, Long> {

    // Cierres de un rango de fechas, los más recientes primero
    List<CierreTurno> findByCerradoEnGreaterThanEqualAndCerradoEnLessThanOrderByCerradoEnDesc(
            LocalDateTime inicio, LocalDateTime fin);
}
