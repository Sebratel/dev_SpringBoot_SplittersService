package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.config.MassivaProperties;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import br.com.sebratel.splitters.massiva.integration.VoalleClient;
import br.com.sebratel.splitters.repository.erp.splitters.StatusProtocoloRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** Encerra ou cancela na Voalle e, na duvida, confere o status real no banco dela. */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinalizacaoVoalleService {

    private final VoalleClient voalle;
    private final StatusProtocoloRepository statusRepository;
    private final MassivaProperties properties;

    /** Retorna so se o protocolo estiver mesmo no status pedido; caso contrario lanca {@link VoalleException}. */
    public void finalizar(Long assignmentId, ModoFinalizacao modo, String descricao) {
        try {
            voalle.finalizar(assignmentId, idDe(modo), descricao);
        } catch (VoalleException e) {
            Optional<ModoFinalizacao> atual = consultar(assignmentId, modo, e.isResultadoDesconhecido());
            if (atual.isEmpty()) {
                throw e;
            }
            if (atual.get() != modo) {
                throw new VoalleException("o protocolo já está " + atual.get().statusLocal() + " na Voalle", false, e);
            }
            log.warn("Voalle respondeu com erro, mas o assignment {} esta {}: {}", assignmentId, modo, e.getMessage());
        }
    }

    /** Como o protocolo foi finalizado na Voalle; vazio se esta aberto ou se nao deu para consultar. */
    public Optional<ModoFinalizacao> consultarFinalizacao(Long assignmentId) {
        try {
            return statusRepository.findStatusIds(assignmentId).stream().findFirst().flatMap(this::modoDe);
        } catch (DataAccessException e) {
            log.warn("Nao foi possivel consultar o status do assignment {} no ERP", assignmentId, e);
            return Optional.empty();
        }
    }

    private Optional<ModoFinalizacao> consultar(Long assignmentId, ModoFinalizacao modo, boolean aguardar) {
        int tentativas = aguardar ? Math.max(1, properties.tentativasConsulta()) : 1;
        Optional<ModoFinalizacao> atual = Optional.empty();
        for (int i = 0; i < tentativas && atual.isEmpty(); i++) {
            if (i > 0 && !esperar()) {
                break;
            }
            atual = consultarFinalizacao(assignmentId);
        }
        log.info("Status na Voalle apos erro ao aplicar {} no assignment {}: {}", modo, assignmentId, atual);
        return atual;
    }

    private boolean esperar() {
        try {
            Thread.sleep(properties.intervaloConsulta().toMillis());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private int idDe(ModoFinalizacao modo) {
        return modo == ModoFinalizacao.CANCELAR ? properties.statusCancelado() : properties.statusEncerrado();
    }

    private Optional<ModoFinalizacao> modoDe(int statusId) {
        if (statusId == properties.statusEncerrado()) {
            return Optional.of(ModoFinalizacao.ENCERRAR);
        }
        return statusId == properties.statusCancelado() ? Optional.of(ModoFinalizacao.CANCELAR) : Optional.empty();
    }
}
