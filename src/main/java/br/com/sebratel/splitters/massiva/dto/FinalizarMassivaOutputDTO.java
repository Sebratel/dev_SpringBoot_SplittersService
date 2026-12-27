package br.com.sebratel.splitters.massiva.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Mesmo formato do antigo {@code /api/massiva/finalize}. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FinalizarMassivaOutputDTO(
        boolean ok,
        String localHistoryWarning,
        InfraCancelDTO infraCancel,
        MassivasLigadasDTO linkedMassivaCancel) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InfraCancelDTO(Long protocol, boolean ok, String reason, Boolean unverified, Boolean keptOpen,
                                 List<Long> openMassivas) {
    }

    public record MassivasLigadasDTO(List<Long> cancelled, List<FalhaDTO> failed) {
    }

    public record FalhaDTO(Long protocol, String reason) {
    }
}
