package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.exceptions.InvalidMassiveRequestException;
import br.com.sebratel.splitters.massiva.dto.AfetadosInputDTO;
import br.com.sebratel.splitters.massiva.dto.AfetadosInputDTO.ClienteDTO;
import br.com.sebratel.splitters.massiva.dto.PrevisaoInputDTO;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AtualizacaoMassivaServiceTest extends MassivaTestBase {

    private final AfetadosInputDTO afetados = new AfetadosInputDTO(1L, 11L,
            List.of(new ClienteDTO("a@x", 7L), new ClienteDTO("a@x", 7L), new ClienteDTO("b@x", null)), json("{}"));
    private final PrevisaoInputDTO previsao = new PrevisaoInputDTO(11L, "2026-03-04T05:06:07");

    @BeforeEach
    void massivaAberta() {
        inserir(1, 11, null);
        when(voalle.registrarAfetados(any())).thenReturn(json("{\"success\":true}"));
        when(voalle.atualizarPrevisao(anyLong(), anyString())).thenReturn(json("{\"success\":true}"));
    }

    private MassivaOperacaoException falhaNosAfetados() {
        return catchThrowableOfType(MassivaOperacaoException.class, () -> atualizacao.registrarAfetados(afetados));
    }

    @Test
    @DisplayName("Afetados nos dois lados; repetir nao duplica")
    void afetadosNosDois() {
        atualizacao.registrarAfetados(afetados);
        atualizacao.registrarAfetados(afetados);

        assertThat(contar("massiva_affected_clients")).isEqualTo(2);
    }

    @Test
    @DisplayName("Afetados: MariaDB falhou, o gateway nao e chamado")
    void afetadosBancoFalha() {
        doThrow(new DataAccessResourceFailureException("fora")).when(repository).salvarAfetados(anyLong(), anyList());

        assertThat(falhaNosAfetados().getCodigo()).isEqualTo(Codigo.BANCO_INDISPONIVEL);
        verifyNoInteractions(voalle);
    }

    @Test
    @DisplayName("Afetados: gateway falhou, o MariaDB volta atras e a massiva segue aberta")
    void afetadosGatewayFalha() {
        when(voalle.registrarAfetados(any())).thenThrow(recusa());

        assertThat(falhaNosAfetados().getCodigo()).isEqualTo(Codigo.VOALLE_RECUSOU);
        assertThat(contar("massiva_affected_clients")).isZero();
        assertThat(status(1)).isEqualTo("aberta");
    }

    @Test
    @DisplayName("Afetados: se o massivas-service cancelou o protocolo sozinho, o MariaDB acompanha")
    void afetadosProtocoloCancelado() {
        when(voalle.registrarAfetados(any())).thenThrow(recusa());
        when(erp.findStatusIds(11L)).thenReturn(List.of(CANCELADO));

        assertThat(falhaNosAfetados()).hasMessageContaining("cancelada na Voalle");
        assertThat(status(1)).isEqualTo("cancelada");
        assertThat(contar("massiva_affected_clients")).isZero();
    }

    @Test
    @DisplayName("Previsao nos dois lados")
    void previsaoNosDois() {
        atualizacao.atualizarPrevisao(1L, previsao);

        verify(voalle).atualizarPrevisao(1L, "2026-03-04T05:06:07");
        assertThat(lerPrevisao()).isEqualTo(LocalDateTime.of(2026, 3, 4, 5, 6, 7));
    }

    @Test
    @DisplayName("Previsao: gateway falhou, o MariaDB mantem a anterior")
    void previsaoGatewayFalha() {
        when(voalle.atualizarPrevisao(anyLong(), anyString())).thenThrow(semResposta());

        assertThatThrownBy(() -> atualizacao.atualizarPrevisao(1L, previsao))
                .isInstanceOf(MassivaOperacaoException.class);
        assertThat(lerPrevisao()).isNull();
    }

    @Test
    @DisplayName("Previsao invalida nem comeca")
    void previsaoInvalida() {
        assertThatThrownBy(() -> atualizacao.atualizarPrevisao(1L, new PrevisaoInputDTO(null, "amanha")))
                .isInstanceOf(InvalidMassiveRequestException.class);
        verifyNoInteractions(voalle);
    }

    private LocalDateTime lerPrevisao() {
        return jdbc.queryForObject("SELECT expected_close_at FROM massiva_history", LocalDateTime.class);
    }
}
