package br.com.sebratel.splitters.massiva.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Encerramento ou cancelamento; classificacao so no encerramento. */
public record FinalizarMassivaInputDTO(
        @NotNull ModoFinalizacao mode,
        @NotNull @Positive Long protocol,
        @NotNull @Positive Long assignmentId,
        @NotBlank @Size(min = 3, max = 4000) String description,
        String closedBy,
        String tipoIncidente,
        String impacto,
        String area,
        String tecnologia,
        String classificacao,
        String cnl) {

    /** Outra massiva finalizada em cascata, com o texto e o autor da original. */
    public FinalizarMassivaInputDTO paraCascata(Long outroProtocolo, Long outroAssignment, String texto) {
        return new FinalizarMassivaInputDTO(mode, outroProtocolo, outroAssignment, texto, closedBy,
                null, null, null, null, null, null);
    }
}
