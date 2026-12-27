package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Abertura de UM ponto de acesso.
 *
 * @param accessPointCode ponto de acesso do protocolo
 * @param voalle          corpo repassado como esta para {@code /massivas/salvar-massiva-via-api}
 * @param historico       dados locais; {@code results} e ignorado (protocolo vem da resposta da Voalle)
 */
public record AbrirMassivaInputDTO(
        @NotBlank String accessPointCode,
        @NotNull JsonNode voalle,
        @NotNull HistoricoAberturaDTO historico) {
}
