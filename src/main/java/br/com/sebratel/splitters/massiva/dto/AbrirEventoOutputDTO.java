package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Resultado da abertura do evento. Com {@code failures}, os pontos de {@code results} foram abertos e completados. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AbrirEventoOutputDTO(
        List<AbertoDTO> results,
        List<FalhaDTO> failures,
        Integer afetadosPostedCount,
        Boolean autoClosedWithoutClients,
        String followUpWarning,
        Long infraProtocol,
        Long infraAssignmentId,
        Integer excludedClientsCount,
        List<Long> excludedClientsEventProtocols) {

    @JsonInclude
    public record AbertoDTO(String accessPointCode, Long protocol, Long assignmentId, String message) {
    }

    public record FalhaDTO(String accessPointCode, String message) {
    }
}
