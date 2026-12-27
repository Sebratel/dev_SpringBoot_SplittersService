package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.dto.AbrirEventoInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirEventoOutputDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO.ErroDTO;
import br.com.sebratel.splitters.massiva.dto.SituacaoAberturaDTO.Estado;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.painel.support.PainelException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Um evento com muitos pontos de acesso pode demorar mais que o limite do nginx. A abertura continua aqui e quem
 * perdeu a resposta pergunta o resultado pela chave, em vez de abrir de novo. Em memoria: vale para uma replica.
 */
@Component
public class RegistroDeAberturas {

    private static final Duration VALIDADE = Duration.ofMinutes(30);
    private static final SituacaoAberturaDTO DESCONHECIDA =
            new SituacaoAberturaDTO(Estado.DESCONHECIDA, null, null);

    private record Abertura(AbrirEventoInputDTO pedido, SituacaoAberturaDTO situacao, Instant em) {

        boolean emAndamento() {
            return situacao.status() == Estado.EM_ANDAMENTO;
        }

        /** Mesmo pedido que ja abriu tudo: devolve o resultado, nao abre outra vez. */
        boolean responde(AbrirEventoInputDTO outro) {
            return situacao.status() == Estado.CONCLUIDA && situacao.result().failures().isEmpty()
                    && pedido.equals(outro);
        }
    }

    private final Map<String, Abertura> aberturas = new ConcurrentHashMap<>();

    public SituacaoAberturaDTO consultar(String chave) {
        Abertura abertura = aberturas.get(chave);
        return abertura == null ? DESCONHECIDA : abertura.situacao();
    }

    public AbrirEventoOutputDTO executar(String chave, AbrirEventoInputDTO pedido,
                                         Supplier<AbrirEventoOutputDTO> abrir) {
        if (chave == null || chave.isBlank()) {
            return abrir.get();
        }
        Instant limite = Instant.now().minus(VALIDADE);
        aberturas.values().removeIf(a -> !a.emAndamento() && a.em().isBefore(limite));

        Abertura nova = registro(pedido, Estado.EM_ANDAMENTO, null, null);
        Abertura atual = aberturas.compute(chave,
                (k, a) -> a != null && (a.emAndamento() || a.responde(pedido)) ? a : nova);
        if (atual != nova) {
            if (atual.emAndamento()) {
                throw new MassivaOperacaoException(Codigo.ABERTURA_EM_ANDAMENTO,
                        "Esta abertura já está em andamento.", null);
            }
            return atual.situacao().result();
        }
        try {
            AbrirEventoOutputDTO resultado = abrir.get();
            aberturas.put(chave, registro(pedido, Estado.CONCLUIDA, resultado, null));
            return resultado;
        } catch (RuntimeException e) {
            aberturas.put(chave, registro(pedido, Estado.FALHOU, null, erro(e)));
            throw e;
        }
    }

    private static Abertura registro(AbrirEventoInputDTO pedido, Estado estado, AbrirEventoOutputDTO resultado,
                                     ErroDTO erro) {
        return new Abertura(pedido, new SituacaoAberturaDTO(estado, resultado, erro), Instant.now());
    }

    private static ErroDTO erro(RuntimeException e) {
        if (e instanceof MassivaOperacaoException operacao) {
            return new ErroDTO(operacao.getCodigo().name(), e.getMessage(), null);
        }
        if (e instanceof PainelException painel) {
            return new ErroDTO(painel.getCodigo(), e.getMessage(), painel.getExtras());
        }
        return new ErroDTO("ERRO_INESPERADO", "Ocorreu um erro inesperado. Confira no Elleven antes de repetir.", null);
    }
}
