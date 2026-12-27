package br.com.sebratel.splitters.massiva.dto;

import jakarta.validation.constraints.NotBlank;

/** Nova previsao de encerramento, em horario de parede de Brasilia ({@code yyyy-MM-ddTHH:mm:ss}). */
public record PrevisaoInputDTO(Long assignmentId, @NotBlank String expectedCloseAt) {
}
