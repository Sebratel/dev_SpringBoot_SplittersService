package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.dto.AbrirInfraInputDTO;
import br.com.sebratel.splitters.massiva.dto.AbrirMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO;
import br.com.sebratel.splitters.massiva.dto.HistoricoAberturaDTO.ResultadoDTO;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import br.com.sebratel.splitters.massiva.integration.VoalleClient;
import br.com.sebratel.splitters.massiva.repository.MassivaHistoryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * Aberturas. O protocolo nasce na Voalle, entao ela vem primeiro: se recusar, o MariaDB nao e tocado; se o
 * MariaDB falhar depois, o protocolo recem-aberto e cancelado na Voalle.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AberturaMassivaService {

    static final String PENDENCIA_MASSIVA = "infra_para_massiva";
    private static final int TENTATIVAS_GRAVACAO = 2;

    private final VoalleClient voalle;
    private final FinalizacaoVoalleService finalizacaoVoalle;
    private final MassivaHistoryRepository repository;
    private final ChavesDeAbertura chaves;
    @Qualifier("massivaTransaction")
    private final TransactionTemplate massivaTransaction;

    record Protocolo(Long protocol, Long assignmentId) {
    }

    /** @return a resposta da Voalle, sem alteracao. */
    public JsonNode abrir(AbrirMassivaInputDTO input, String idempotencyKey) {
        return abrirNosDois("massiva", idempotencyKey,
                () -> voalle.abrirMassiva(input.voalle(), chaves.atual(idempotencyKey)),
                aberto -> {
                    HistoricoAberturaDTO historico = input.historico();
                    repository.salvarAbertura(historico, new ResultadoDTO(aberto.protocol(), aberto.assignmentId(),
                            input.accessPointCode(), historico.title(), historico.affectedClients()));
                });
    }

    /** Abre a infra e a vincula as massivas; sem o vinculo ela ficaria orfa, entao e cancelada. */
    public JsonNode abrirInfra(AbrirInfraInputDTO input, String idempotencyKey) {
        return abrirNosDois("infra", idempotencyKey,
                () -> voalle.abrirInfra(input.voalle(), chaves.atual(idempotencyKey)),
                aberto -> {
                    if (aberto.protocol() == null || aberto.assignmentId() == null) {
                        throw new IllegalStateException("a Voalle nao devolveu protocolo e assignment da infra");
                    }
                    int vinculadas = repository.vincularInfra(input.massivaProtocols(), aberto.protocol(),
                            aberto.assignmentId());
                    if (vinculadas == 0) {
                        throw new IllegalStateException("nenhuma das massivas esta no historico local");
                    }
                });
    }

    /** Gravacao final: completa a linha criada em {@link #abrir}. So MariaDB, o status na Voalle nao muda. */
    public int completarHistorico(HistoricoAberturaDTO historico) {
        Integer gravados = massivaTransaction.execute(status -> {
            int total = 0;
            for (ResultadoDTO resultado : historico.resultados()) {
                if (resultado.protocol() != null || resultado.assignmentId() != null) {
                    repository.salvarAbertura(historico, resultado);
                    total++;
                }
            }
            return total;
        });
        return gravados == null ? 0 : gravados;
    }

    private JsonNode abrirNosDois(String tipo, String idempotencyKey, Supplier<JsonNode> naVoalle,
                                  GravacaoLocal gravacao) {
        exigirBanco();
        JsonNode resposta;
        try {
            resposta = naVoalle.get();
        } catch (VoalleException e) {
            throw e.isResultadoDesconhecido()
                    ? new MassivaOperacaoException(Codigo.VOALLE_SEM_CONFIRMACAO,
                    "A Voalle não confirmou a abertura (" + e.getMessage() + "). Ela pode ter criado o protocolo: "
                            + "confira no Elleven antes de tentar de novo.", e)
                    : new MassivaOperacaoException(Codigo.VOALLE_RECUSOU,
                    "A Voalle recusou a abertura: " + e.getMessage() + ". Nada foi gravado.", e);
        }
        Protocolo aberto = lerProtocolo(resposta);
        if (aberto.protocol() == null && aberto.assignmentId() == null) {
            throw new MassivaOperacaoException(Codigo.VOALLE_SEM_CONFIRMACAO,
                    "A Voalle respondeu sem o número do protocolo. Confira no Elleven antes de tentar de novo.", null);
        }
        try {
            gravarComNovaTentativa(aberto, gravacao);
        } catch (DataAccessException | TransactionException | IllegalStateException e) {
            log.error("Falha ao gravar a {} {} no MariaDB; desfazendo na Voalle", tipo, aberto, e);
            throw desfazer(tipo, aberto, idempotencyKey, e);
        }
        return resposta;
    }

    private void exigirBanco() {
        try {
            repository.verificarConexao();
        } catch (DataAccessException e) {
            throw new MassivaOperacaoException(Codigo.BANCO_INDISPONIVEL,
                    "O banco do Splitters está indisponível. Nada foi aberto na Voalle.", e);
        }
    }

    private void gravarComNovaTentativa(Protocolo aberto, GravacaoLocal gravacao) {
        for (int tentativa = 1; ; tentativa++) {
            try {
                massivaTransaction.executeWithoutResult(status -> gravacao.gravar(aberto));
                return;
            } catch (DataAccessException | TransactionException e) {
                if (tentativa >= TENTATIVAS_GRAVACAO) {
                    throw e;
                }
                log.warn("Tentativa {} de gravar {} falhou", tentativa, aberto, e);
            }
        }
    }

    private MassivaOperacaoException desfazer(String tipo, Protocolo aberto, String idempotencyKey,
                                              RuntimeException causa) {
        String descricao = "Cancelado automaticamente: a " + tipo + " não pôde ser registrada no Splitters.";
        // Uma nova tentativa com a mesma chave receberia, do cache do massivas-service, o protocolo cancelado.
        chaves.descartar(idempotencyKey);
        try {
            if (aberto.assignmentId() == null) {
                throw new VoalleException("resposta sem assignmentId", false, null);
            }
            finalizacaoVoalle.finalizar(aberto.assignmentId(), ModoFinalizacao.CANCELAR, descricao);
        } catch (VoalleException e) {
            log.error("COMPENSACAO FALHOU: {} {} esta aberta na Voalle e sem registro no MariaDB", tipo, aberto, e);
            registrarPendencia(aberto, descricao, e);
            return new MassivaOperacaoException(Codigo.COMPENSACAO_FALHOU,
                    "O protocolo " + aberto.protocol() + " foi aberto na Voalle, mas não foi registrado no Splitters "
                            + "e o cancelamento automático falhou (" + e.getMessage() + "). Cancele-o no Elleven.", causa);
        }
        return new MassivaOperacaoException(Codigo.OPERACAO_DESFEITA,
                "Não foi possível registrar no Splitters, então o protocolo " + aberto.protocol()
                        + " foi cancelado na Voalle. Pode tentar de novo.", causa);
    }

    private void registrarPendencia(Protocolo aberto, String descricao, VoalleException erro) {
        if (aberto.assignmentId() == null) {
            return;
        }
        try {
            repository.registrarPendencia(PENDENCIA_MASSIVA, null, aberto.protocol(), aberto.assignmentId(), descricao,
                    ModoFinalizacao.CANCELAR, erro.getMessage());
        } catch (DataAccessException e) {
            log.error("Pendencia de {} nao pode ser registrada", aberto, e);
        }
    }

    static Protocolo lerProtocolo(JsonNode resposta) {
        JsonNode dados = resposta == null ? null : resposta.path("data").path("response");
        return new Protocolo(positivo(dados, "protocol"), positivo(dados, "assignmentId"));
    }

    private static Long positivo(JsonNode dados, String campo) {
        long valor = dados == null ? 0 : dados.path(campo).asLong(0);
        return valor > 0 ? valor : null;
    }

    @FunctionalInterface
    private interface GravacaoLocal {
        void gravar(Protocolo aberto);
    }
}
