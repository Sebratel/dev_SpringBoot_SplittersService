package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

/**
 * @param clients copia local (verificacao de sinal)
 * @param voalle  corpo repassado como esta para {@code POST /afetados}
 */
public record AfetadosInputDTO(
        @NotNull @Positive Long protocol,
        @NotNull @Positive Long assignmentId,
        List<ClienteDTO> clients,
        @NotNull JsonNode voalle) {

    public record ClienteDTO(String pppoe, Long contractId) {
    }

    public List<ClienteDTO> clientes() {
        return clients == null ? List.of() : clients;
    }
}
