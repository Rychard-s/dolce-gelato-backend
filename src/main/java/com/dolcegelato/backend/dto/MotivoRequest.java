package com.dolcegelato.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// Repartidor: por qué no se pudo entregar (cliente ausente, dirección errada, no contesta...)
@Getter @Setter
@NoArgsConstructor
public class MotivoRequest {

    @NotBlank(message = "Indica por qué no se pudo entregar")
    @Size(max = 180, message = "El motivo no debe superar 180 caracteres")
    private String motivo;
}
