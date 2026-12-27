package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.exceptions.InvalidMassiveRequestException;
import br.com.sebratel.splitters.massiva.dto.AfetadosInputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.dto.PrevisaoInputDTO;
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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Afetados e previsao: MariaDB em transacao aberta, gateway, COMMIT (ou ROLLBACK se o gateway falhar). */
@Slf4j
@Service
@RequiredArgsConstructor
public class AtualizacaoMassivaService {

    private static final DateTimeFormatter FORMATO_GATEWAY = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final VoalleClient voalle;
    private final FinalizacaoVoalleService finalizacaoVoalle;
    private final FinalizacaoMassivaService finalizacao;
    private final MassivaHistoryRepository repository;
    @Qualifier("massivaTransaction")
    private final TransactionTemplate massivaTransaction;

    public JsonNode registrarAfetados(AfetadosInputDTO input) {
        try {
            return gravarNosDois(input.protocol(), input.assignmentId(),
                    id -> repository.salvarAfetados(id, input.clientes()),
                    () -> voalle.registrarAfetados(input.voalle()));
        } catch (VoalleException e) {
            throw afetadosNaoRegistrados(input, e);
        }
    }

    public JsonNode atualizarPrevisao(Long protocol, PrevisaoInputDTO input) {
        LocalDateTime previsao = HorarioBrasilia.ler(input.expectedCloseAt());
        if (previsao == null) {
            throw new InvalidMassiveRequestException("Previsão inválida: use yyyy-MM-ddTHH:mm:ss.");
        }
        try {
            return gravarNosDois(protocol, input.assignmentId(),
                    id -> repository.atualizarPrevisao(id, previsao),
                    () -> voalle.atualizarPrevisao(protocol, previsao.format(FORMATO_GATEWAY)));
        } catch (VoalleException e) {
            throw new MassivaOperacaoException(
                    e.isResultadoDesconhecido() ? Codigo.VOALLE_SEM_CONFIRMACAO : Codigo.VOALLE_RECUSOU,
                    "A previsão não foi alterada: " + e.getMessage() + ".", e);
        }
    }

    private JsonNode gravarNosDois(Long protocol, Long assignmentId, Consumer<Long> local, Supplier<JsonNode> remoto) {
        AtomicReference<JsonNode> resposta = new AtomicReference<>();
        try {
            massivaTransaction.executeWithoutResult(status -> {
                Optional<Long> id = repository.travar(protocol, assignmentId);
                if (id.isPresent()) {
                    local.accept(id.get());
                } else {
                    log.warn("Protocolo {} sem registro em massiva_history; atualizado so no gateway", protocol);
                }
                resposta.set(remoto.get());
            });
        } catch (DataAccessException | TransactionException e) {
            throw new MassivaOperacaoException(Codigo.BANCO_INDISPONIVEL, resposta.get() == null
                    ? "O banco do Splitters falhou. Nada foi alterado."
                    : "O gateway foi atualizado, mas o banco do Splitters falhou ao confirmar. Repita a operação.", e);
        }
        return resposta.get();
    }

    /**
     * Ao falhar neste POST, o massivas-service cancela sozinho o protocolo na Voalle. Sem esta conferencia a
     * massiva ficaria cancelada la e "aberta" aqui.
     */
    private MassivaOperacaoException afetadosNaoRegistrados(AfetadosInputDTO input, VoalleException causa) {
        Codigo codigo = causa.isResultadoDesconhecido() ? Codigo.VOALLE_SEM_CONFIRMACAO : Codigo.VOALLE_RECUSOU;
        String motivo = "Os clientes afetados não foram registrados: " + causa.getMessage() + ".";
        Optional<ModoFinalizacao> naVoalle = finalizacaoVoalle.consultarFinalizacao(input.assignmentId());
        if (naVoalle.isEmpty()) {
            return new MassivaOperacaoException(codigo, motivo, causa);
        }
        String status = naVoalle.get().statusLocal();
        String descricao = "Protocolo " + status + " na Voalle: falha ao registrar os clientes afetados.";
        try {
            finalizacao.registrarFinalizadaNaVoalle(new FinalizarMassivaInputDTO(naVoalle.get(), input.protocol(),
                    input.assignmentId(), descricao, "splitters-service", null, null, null, null, null, null));
        } catch (DataAccessException | TransactionException e) {
            log.error("Protocolo {} {} na Voalle e nao atualizado no MariaDB", input.protocol(), status, e);
        }
        return new MassivaOperacaoException(codigo,
                motivo + " O protocolo " + input.protocol() + " foi " + status + " na Voalle.", causa);
    }
}
