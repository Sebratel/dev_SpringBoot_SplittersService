package br.com.sebratel.splitters.massiva.dto;

import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.SplitterDTO;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Abertura de um evento inteiro: o que a pessoa escolheu na tela. Clientes, trava, afetados, infra e historico sao
 * resolvidos aqui. Datas sao horario de parede de Brasilia, sem fuso.
 *
 * @param accessPoints              um protocolo por ponto de acesso
 * @param routes                    PONs escolhidas; vazio nos eventos de sistema
 * @param refreshAffectedCount      a descricao e a automatica: a linha de clientes afetados e recalculada por ponto
 * @param keepOpenWithoutClients    evento de sistema: nao encerra por falta de clientes
 * @param includeConflictingClients inclui tambem quem ja esta em outro evento
 * @param overrideJustification     administrador passando por cima do conflito de splitter
 * @param infra                     nulo quando nao foi pedido protocolo de infraestrutura
 */
public record AbrirEventoInputDTO(
        @NotEmpty List<@Valid @NotNull PontoDTO> accessPoints,
        List<@Valid @NotNull RotaDTO> routes,
        String operatorEmail,
        String operatorName,
        @NotBlank String description,
        @NotBlank String finalDate,
        String eventStart,
        String eventIdentifiedAt,
        String identifiedBy,
        boolean refreshAffectedCount,
        boolean keepOpenWithoutClients,
        boolean includeConflictingClients,
        String overrideJustification,
        @Valid InfraDTO infra) {

    /** @param voalle corpo da abertura deste ponto, no formato do massivas-service */
    public record PontoDTO(@NotBlank String code, String title, @NotNull JsonNode voalle) {
    }

    /** @param splitterCodes filtro dos clientes; vazio vale a PON inteira */
    public record RotaDTO(@NotBlank String apCode, String apDisplayTitle, @NotNull Integer slot,
                          @NotNull Integer port, List<String> splitterCodes, List<SplitterDTO> splitters) {

        public List<SplitterDTO> splittersDaRota() {
            return splitters == null ? List.of() : splitters;
        }
    }

    public record InfraDTO(@NotBlank String type, @NotBlank String label, String siteCode, String signalDbm,
                           String avaria) {
    }

    public List<RotaDTO> rotas() {
        return routes == null ? List.of() : routes;
    }
}
