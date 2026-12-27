package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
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

class EncerramentoMassivaServiceTest extends MassivaTestBase {

    private static FinalizarMassivaInputDTO pedido(ModoFinalizacao modo) {
        return new FinalizarMassivaInputDTO(modo, 1L, 11L, "motivo", "Fulano", "Rompimento", null, null, null, null,
                null);
    }

    private MassivaOperacaoException falha(ModoFinalizacao modo) {
        return catchThrowableOfType(MassivaOperacaoException.class, () -> encerramento.executar(pedido(modo)));
    }

    @Test
    @DisplayName("Encerra nos dois lados, limpa afetados e registra na GMUD ligada")
    void encerraNosDois() {
        inserir(1, 11, null);
        jdbc.update("INSERT INTO gmud_massiva_links VALUES (900, 1)");

        FinalizarMassivaOutputDTO saida = encerramento.executar(pedido(ModoFinalizacao.ENCERRAR));

        assertThat(saida).isEqualTo(new FinalizarMassivaOutputDTO(true, null, null, null));
        assertThat(jdbc.queryForMap("SELECT status, closed_by, tipo_incidente FROM massiva_history"))
                .containsEntry("status", "encerrada").containsEntry("closed_by", "Fulano")
                .containsEntry("tipo_incidente", "Rompimento");
        verify(voalle).finalizar(11L, ENCERRADO, "motivo");
        verify(voalle).removerAfetados(1L);
        assertThat(contar("gmud_events")).isEqualTo(1);
    }

    @Test
    @DisplayName("Primeiro falhou (MariaDB): a Voalle nao e chamada")
    void bancoFalha() {
        inserir(1, 11, null);
        doThrow(new DataAccessResourceFailureException("fora")).when(repository).finalizar(anyLong(), any());

        assertThat(falha(ModoFinalizacao.ENCERRAR).getCodigo()).isEqualTo(Codigo.BANCO_INDISPONIVEL);
        verifyNoInteractions(voalle);
        assertThat(status(1)).isEqualTo("aberta");
    }

    @Test
    @DisplayName("Segundo falhou (Voalle recusou): o MariaDB volta para aberta")
    void voalleRecusa() {
        inserir(1, 11, null);
        doThrow(recusa()).when(voalle).finalizar(anyLong(), anyInt(), anyString());

        assertThat(falha(ModoFinalizacao.CANCELAR).getCodigo()).isEqualTo(Codigo.VOALLE_RECUSOU);
        assertThat(status(1)).isEqualTo("aberta");
        verify(voalle, never()).removerAfetados(anyLong());
    }

    @Test
    @DisplayName("Voalle sem resposta e protocolo aberto no ERP: mantem aberta e pede conferencia")
    void voalleSemConfirmacao() {
        inserir(1, 11, null);
        doThrow(semResposta()).when(voalle).finalizar(anyLong(), anyInt(), anyString());

        assertThat(falha(ModoFinalizacao.ENCERRAR).getCodigo()).isEqualTo(Codigo.VOALLE_SEM_CONFIRMACAO);
        assertThat(status(1)).isEqualTo("aberta");
    }

    @Test
    @DisplayName("Voalle sem resposta, mas encerrada no ERP: conta como sucesso")
    void confirmadaNoErp() {
        inserir(1, 11, null);
        doThrow(semResposta()).when(voalle).finalizar(anyLong(), anyInt(), anyString());
        when(erp.findStatusIds(11L)).thenReturn(List.of(ABERTO), List.of(ENCERRADO));

        assertThat(encerramento.executar(pedido(ModoFinalizacao.ENCERRAR)).ok()).isTrue();
        assertThat(status(1)).isEqualTo("encerrada");
    }

    @Test
    @DisplayName("Ja finalizada na Voalle de outro jeito: nao grava o status pedido")
    void finalizadaDeOutroJeito() {
        inserir(1, 11, null);
        doThrow(recusa()).when(voalle).finalizar(anyLong(), anyInt(), anyString());
        when(erp.findStatusIds(11L)).thenReturn(List.of(CANCELADO));

        assertThat(falha(ModoFinalizacao.ENCERRAR)).hasMessageContaining("cancelada na Voalle");
        assertThat(status(1)).isEqualTo("aberta");
    }

    @Test
    @DisplayName("Commit falhou depois da Voalle: regrava o MariaDB")
    void commitFalhaUmaVez() {
        inserir(1, 11, null);
        commitsQueFalham = 1;

        assertThat(encerramento.executar(pedido(ModoFinalizacao.ENCERRAR)).localHistoryWarning()).isNull();
        assertThat(status(1)).isEqualTo("encerrada");
    }

    @Test
    @DisplayName("Commit falhou de vez depois da Voalle: avisa em vez de fingir sucesso")
    void commitFalhaSempre() {
        inserir(1, 11, null);
        commitsQueFalham = 9;

        assertThat(encerramento.executar(pedido(ModoFinalizacao.ENCERRAR)).localHistoryWarning()).isNotBlank();
    }

    @Test
    @DisplayName("Protocolo sem registro local: finaliza na Voalle e avisa")
    void semRegistroLocal() {
        assertThat(encerramento.executar(pedido(ModoFinalizacao.ENCERRAR)).localHistoryWarning())
                .contains("não há registro local");
    }

    @Test
    @DisplayName("Infra so e cancelada com a ultima massiva aberta")
    void infraMantidaOuCancelada() {
        inserir(1, 11, 50L);
        inserir(2, 12, 50L);

        assertThat(encerramento.executar(pedido(ModoFinalizacao.CANCELAR)).infraCancel())
                .satisfies(infra -> assertThat(infra.keptOpen()).isTrue())
                .satisfies(infra -> assertThat(infra.openMassivas()).containsExactly(2L));
        verify(voalle, never()).finalizar(eq(50L), anyInt(), anyString());

        FinalizarMassivaInputDTO ultima = new FinalizarMassivaInputDTO(ModoFinalizacao.CANCELAR, 2L, 12L, "motivo",
                null, null, null, null, null, null, null);
        assertThat(encerramento.executar(ultima).infraCancel().ok()).isTrue();
        verify(voalle).finalizar(eq(50L), eq(CANCELADO), anyString());
    }

    @Test
    @DisplayName("Infra que nao cancelou vira pendencia, sem desfazer a massiva")
    void infraFalha() {
        inserir(1, 11, 50L);
        doThrow(recusa()).when(voalle).finalizar(eq(50L), anyInt(), anyString());

        assertThat(encerramento.executar(pedido(ModoFinalizacao.CANCELAR)).infraCancel().ok()).isFalse();
        assertThat(status(1)).isEqualTo("cancelada");
        assertThat(jdbc.queryForObject("SELECT kind FROM massiva_cascade_pending", String.class))
                .isEqualTo("massiva_para_infra");
    }

    @Test
    @DisplayName("Finalizar a infra leva as massivas junto; a que falhar continua aberta e vira pendencia")
    void massivasDaInfra() {
        inserir(2, 12, 11L);
        inserir(3, 13, 11L);
        doThrow(recusa()).when(voalle).finalizar(eq(13L), anyInt(), anyString());

        FinalizarMassivaOutputDTO saida = encerramento.executar(pedido(ModoFinalizacao.ENCERRAR));

        assertThat(saida.linkedMassivaCancel().cancelled()).containsExactly(2L);
        assertThat(saida.linkedMassivaCancel().failed()).singleElement()
                .satisfies(falha -> assertThat(falha.protocol()).isEqualTo(3L));
        assertThat(status(2)).isEqualTo("encerrada");
        assertThat(status(3)).isEqualTo("aberta");
        assertThat(contar("massiva_cascade_pending")).isEqualTo(1);
    }
}
