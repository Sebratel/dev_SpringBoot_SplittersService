package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO.FalhaDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO.Estado;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.massiva.service.RegistroDeAberturas;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class RegistroDeAberturasTest {

    private final RegistroDeAberturas registro = new RegistroDeAberturas();
    private final AtomicInteger execucoes = new AtomicInteger();

    private static AbrirEventoInputDTO pedido(String descricao) {
        return new AbrirEventoInputDTO(List.of(), List.of(), null, null, descricao, "x", null, null, null, false, false,
                false, null, null);
    }

    private AbrirEventoOutputDTO resultado(FalhaDTO... falhas) {
        execucoes.incrementAndGet();
        return new AbrirEventoOutputDTO(List.of(), List.of(falhas), null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("Repetir o pedido que ja abriu devolve o resultado sem abrir de novo")
    void repetido() {
        AbrirEventoOutputDTO primeiro = registro.executar("k", pedido("a"), this::resultado);

        assertThat(registro.executar("k", pedido("a"), this::resultado)).isSameAs(primeiro);
        assertThat(execucoes).hasValue(1);
        assertThat(registro.consultar("k").status()).isEqualTo(Estado.CONCLUIDA);

        registro.executar("k", pedido("outra selecao"), this::resultado);
        assertThat(execucoes).hasValue(2);
    }

    @Test
    @DisplayName("Durante a abertura, a mesma chave e recusada e a consulta diz que esta em andamento")
    void emAndamento() {
        registro.executar("k", pedido("a"), () -> {
            assertThat(registro.consultar("k").status()).isEqualTo(Estado.EM_ANDAMENTO);
            assertThat(catchThrowableOfType(MassivaOperacaoException.class,
                    () -> registro.executar("k", pedido("a"), this::resultado)).getCodigo())
                    .isEqualTo(Codigo.ABERTURA_EM_ANDAMENTO);
            return resultado();
        });
        assertThat(execucoes).hasValue(1);
    }

    @Test
    @DisplayName("Falha fica registrada para consulta e permite tentar de novo")
    void falha() {
        catchThrowableOfType(MassivaOperacaoException.class, () -> registro.executar("k", pedido("a"), () -> {
            throw new MassivaOperacaoException(Codigo.BANCO_INDISPONIVEL, "fora", null);
        }));

        assertThat(registro.consultar("k").status()).isEqualTo(Estado.FALHOU);
        assertThat(registro.consultar("k").error().code()).isEqualTo("BANCO_INDISPONIVEL");
        registro.executar("k", pedido("a"), () -> resultado(new FalhaDTO("AP", "x")));
        registro.executar("k", pedido("a"), this::resultado);
        assertThat(execucoes).hasValue(2);
    }

    @Test
    @DisplayName("Chave que nunca chegou e desconhecida; sem chave nada e guardado")
    void desconhecida() {
        registro.executar(null, pedido("a"), this::resultado);
        assertThat(registro.consultar("k").status()).isEqualTo(Estado.DESCONHECIDA);
    }
}
