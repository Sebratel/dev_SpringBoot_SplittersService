package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * @param massivaProtocols massivas que passam a apontar para a infra aberta
 * @param voalle           corpo repassado como esta para {@code /massivas/abrir-protocolo-infra-via-api}
 */
public record AbrirInfraInputDTO(@NotEmpty List<Long> massivaProtocols, @NotNull JsonNode voalle) {
}
