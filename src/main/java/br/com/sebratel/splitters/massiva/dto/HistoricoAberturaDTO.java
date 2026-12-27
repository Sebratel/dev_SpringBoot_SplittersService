package br.com.sebratel.splitters.massiva.dto;

import java.util.List;

/**
 * Dados locais da abertura ({@code massiva_history}); mesmo formato do antigo {@code /api/massiva/history/open}.
 * Datas sao horario de parede de Brasilia, sem fuso.
 */
public record HistoricoAberturaDTO(
        String operatorEmail,
        String title,
        List<SplitterDTO> splitterEntries,
        List<ResultadoDTO> results,
        Integer affectedClients,
        String expectedCloseAt,
        String eventIdentifiedAt,
        String eventStartAt,
        String openedAt,
        Boolean autoClosedWithoutClients,
        String closeDescription,
        String closedAt,
        Long infraProtocol,
        Long infraAssignmentId,
        String identifiedBy,
        Boolean complete) {

    public record SplitterDTO(String code, String label) {
    }

    /** Um protocolo por ponto de acesso. */
    public record ResultadoDTO(Long protocol, Long assignmentId, String accessPointCode, String title,
                               Integer affectedClients) {
    }

    public List<SplitterDTO> splitters() {
        return splitterEntries == null ? List.of() : splitterEntries;
    }

    public List<ResultadoDTO> resultados() {
        return results == null ? List.of() : results;
    }

    public boolean autoEncerrada() {
        return Boolean.TRUE.equals(autoClosedWithoutClients);
    }

    /** Completa por padrao; {@code false} so enquanto faltam afetados e infra. */
    public boolean completa() {
        return !Boolean.FALSE.equals(complete);
    }
}
