package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.massiva.dto.AbrirInfraInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.ResultadoDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.SplitterDTO;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AberturaMassivaServiceTest extends MassivaTestBase {

    private static final DataAccessResourceFailureException BANCO_FORA =
            new DataAccessResourceFailureException("fora do ar");
    private final JsonNode resposta = json("{\"success\":true,\"data\":{\"response\":"
            + "{\"protocol\":100,\"assignmentId\":200}}}");
    private final AbrirMassivaInputDTO input = new AbrirMassivaInputDTO("AP1", json("{\"x\":1}"), historico(false));

    private static HistoricoAberturaDTO historico(boolean completa, ResultadoDTO... resultados) {
        return new HistoricoAberturaDTO("op", "Queda", List.of(new SplitterDTO("S1", "Splitter 1")),
                List.of(resultados), 5, "2026-01-02T10:00:00", null, null, "2026-01-02T08:00:00", null, null, null,
                null, null, "NOC", completa);
    }

    @BeforeEach
    void voalleAceita() {
        when(voalle.abrirMassiva(any(), any())).thenReturn(resposta);
        when(voalle.abrirInfra(any(), any())).thenReturn(resposta);
    }

    private MassivaOperacaoException falhaAoAbrir() {
        return catchThrowableOfType(MassivaOperacaoException.class, () -> abertura.abrir(input, "chave"));
    }

    @Test
    @DisplayName("Abre na Voalle e grava o mesmo protocolo no MariaDB")
    void gravaNosDois() {
        assertThat(abertura.abrir(input, "chave")).isEqualTo(resposta);

        assertThat(status(100)).isEqualTo("aberta");
        assertThat(jdbc.queryForObject("SELECT history_complete FROM massiva_history", Integer.class)).isZero();
        assertThat(contar("massiva_history_splitters")).isEqualTo(1);
    }

    @Test
    @DisplayName("Primeiro falhou (Voalle recusou): nada vai para o MariaDB")
    void voalleRecusa() {
        when(voalle.abrirMassiva(any(), any())).thenThrow(recusa());

        assertThat(falhaAoAbrir().getCodigo()).isEqualTo(Codigo.VOALLE_RECUSOU);
        assertThat(contar("massiva_history")).isZero();
    }

    @Test
    @DisplayName("Voalle sem resposta: nao grava e avisa que o protocolo pode existir")
    void voalleSemResposta() {
        when(voalle.abrirMassiva(any(), any())).thenThrow(semResposta());

        assertThat(falhaAoAbrir().getCodigo()).isEqualTo(Codigo.VOALLE_SEM_CONFIRMACAO);
        assertThat(contar("massiva_history")).isZero();
    }

    @Test
    @DisplayName("MariaDB ja indisponivel: a Voalle nem e chamada")
    void bancoForaAntes() {
        doThrow(BANCO_FORA).when(repository).verificarConexao();

        assertThat(falhaAoAbrir().getCodigo()).isEqualTo(Codigo.BANCO_INDISPONIVEL);
        verifyNoInteractions(voalle);
    }

    @Test
    @DisplayName("Segundo falhou (MariaDB): o protocolo e cancelado na Voalle")
    void bancoFalhaDepois() {
        doThrow(BANCO_FORA).when(repository).salvarAbertura(any(), any());

        MassivaOperacaoException erro = falhaAoAbrir();

        assertThat(erro.getCodigo()).isEqualTo(Codigo.OPERACAO_DESFEITA);
        assertThat(erro).hasMessageContaining("100");
        verify(voalle).finalizar(eq(200L), eq(CANCELADO), anyString());
        assertThat(contar("massiva_history")).isZero();
    }

    @Test
    @DisplayName("Falha passageira do MariaDB: tenta de novo e nao cancela nada")
    void commitFalhaUmaVez() {
        commitsQueFalham = 1;

        abertura.abrir(input, "chave");

        assertThat(status(100)).isEqualTo("aberta");
        verify(voalle, never()).finalizar(anyLong(), anyInt(), anyString());
    }

    @Test
    @DisplayName("Cancelamento tambem falhou: informa o protocolo e deixa pendencia para reprocessar")
    void compensacaoFalha() {
        commitsQueFalham = 2;
        doThrow(semResposta()).when(voalle).finalizar(anyLong(), anyInt(), anyString());

        MassivaOperacaoException erro = falhaAoAbrir();

        assertThat(erro.getCodigo()).isEqualTo(Codigo.COMPENSACAO_FALHOU);
        assertThat(erro).hasMessageContaining("100");
        assertThat(jdbc.queryForMap("SELECT kind, target_assignment_id, mode, status FROM massiva_cascade_pending"))
                .containsEntry("kind", "infra_para_massiva").containsEntry("target_assignment_id", 200L)
                .containsEntry("mode", "cancelar").containsEntry("status", "pendente");
    }

    @Test
    @DisplayName("Cancelamento sem resposta, mas o ERP mostra cancelado: operacao desfeita")
    void compensacaoConfirmadaNoErp() {
        commitsQueFalham = 2;
        doThrow(semResposta()).when(voalle).finalizar(anyLong(), anyInt(), anyString());
        when(erp.findStatusIds(200L)).thenReturn(List.of(CANCELADO));

        assertThat(falhaAoAbrir().getCodigo()).isEqualTo(Codigo.OPERACAO_DESFEITA);
        assertThat(contar("massiva_cascade_pending")).isZero();
    }

    @Test
    @DisplayName("Nova tentativa apos desfazer usa outra chave, senao viria o protocolo cancelado do cache")
    void trocaIdempotencyKey() {
        commitsQueFalham = 2;
        falhaAoAbrir();

        abertura.abrir(input, "chave");

        verify(voalle).abrirMassiva(any(), eq("chave"));
        verify(voalle).abrirMassiva(any(), eq("chave:r1"));
    }

    @Test
    @DisplayName("Resposta sem protocolo nao e tratada como sucesso")
    void respostaSemProtocolo() {
        when(voalle.abrirMassiva(any(), any())).thenReturn(json("{\"success\":true}"));

        assertThat(falhaAoAbrir().getCodigo()).isEqualTo(Codigo.VOALLE_SEM_CONFIRMACAO);
    }

    @Test
    @DisplayName("Infra e vinculada a todas as massivas")
    void infraVinculada() {
        inserir(1, 11, null);
        inserir(2, 12, null);

        abertura.abrirInfra(new AbrirInfraInputDTO(List.of(1L, 2L), json("{}")), null);

        assertThat(jdbc.queryForList("SELECT infra_protocol FROM massiva_history", Long.class))
                .containsExactly(100L, 100L);
    }

    @Test
    @DisplayName("Infra sem massiva no historico ficaria orfa: e cancelada")
    void infraOrfa() {
        MassivaOperacaoException erro = catchThrowableOfType(MassivaOperacaoException.class,
                () -> abertura.abrirInfra(new AbrirInfraInputDTO(List.of(1L), json("{}")), null));

        assertThat(erro.getCodigo()).isEqualTo(Codigo.OPERACAO_DESFEITA);
        verify(voalle).finalizar(eq(200L), eq(CANCELADO), anyString());
    }

    @Test
    @DisplayName("Historico final completa a linha, sem duplicar e sem reabrir massiva cancelada")
    void historicoFinal() {
        abertura.abrir(input, "chave");
        jdbc.update("UPDATE massiva_history SET status = 'cancelada'");

        int gravados = abertura.completarHistorico(
                historico(true, new ResultadoDTO(100L, 200L, "AP1", null, 9), new ResultadoDTO(null, null, "x", null, 0)));

        assertThat(gravados).isEqualTo(1);
        assertThat(contar("massiva_history")).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT status, affected_clients, history_complete FROM massiva_history"))
                .containsEntry("status", "cancelada").containsEntry("affected_clients", 9);
    }
}
