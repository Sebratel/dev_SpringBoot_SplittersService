package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException.Codigo;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import br.com.sebratel.splitters.massiva.integration.VoalleClient;
import br.com.sebratel.splitters.massiva.repository.MassivaHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Encerra ou cancela UMA massiva nos dois lados.
 *
 * <p>A Voalle nao reabre protocolo, entao o lado reversivel vem primeiro: o MariaDB e alterado numa transacao
 * ainda aberta, a Voalle e chamada e so depois vem o COMMIT. MariaDB falhou: a Voalle nem e chamada. Voalle
 * falhou: ROLLBACK, e o status continua "aberta" nos dois.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinalizacaoMassivaService {

    private static final String SEM_REGISTRO =
            "Finalizada no Elleven, mas não há registro local desse protocolo para atualizar.";
    private static final String COMMIT_FALHOU = "Finalizada no Elleven, mas o registro local falhou. "
            + "A conferência automática vai corrigir o histórico.";

    private final VoalleClient voalle;
    private final FinalizacaoVoalleService finalizacaoVoalle;
    private final MassivaHistoryRepository repository;
    @Qualifier("massivaTransaction")
    private final TransactionTemplate massivaTransaction;

    /** @return aviso para quem opera, quando os dois lados nao puderam ser igualados. */
    public Optional<String> finalizar(FinalizarMassivaInputDTO input) {
        AtomicBoolean finalizadaNaVoalle = new AtomicBoolean();
        Optional<String> aviso;
        try {
            Boolean registrada = massivaTransaction.execute(status -> {
                boolean encontrada = gravarLocal(input);
                finalizacaoVoalle.finalizar(input.assignmentId(), input.mode(), input.description());
                finalizadaNaVoalle.set(true);
                return encontrada;
            });
            aviso = Boolean.TRUE.equals(registrada) ? Optional.empty() : Optional.of(SEM_REGISTRO);
        } catch (VoalleException e) {
            throw naoFinalizada(e);
        } catch (DataAccessException | TransactionException e) {
            if (!finalizadaNaVoalle.get()) {
                throw new MassivaOperacaoException(Codigo.BANCO_INDISPONIVEL,
                        "O banco do Splitters falhou. Nada foi alterado na Voalle.", e);
            }
            aviso = repetirGravacao(input, e);
        }
        limparAfetados(input.protocol());
        return aviso;
    }

    /** Iguala o MariaDB a um protocolo que a Voalle ja finalizou por conta propria. */
    public void registrarFinalizadaNaVoalle(FinalizarMassivaInputDTO input) {
        massivaTransaction.executeWithoutResult(status -> gravarLocal(input));
    }

    private boolean gravarLocal(FinalizarMassivaInputDTO input) {
        Optional<Long> id = repository.travar(input.protocol(), input.assignmentId());
        id.ifPresent(encontrado -> repository.finalizar(encontrado, input));
        return id.isPresent();
    }

    /** So o COMMIT falhou, com a Voalle ja finalizada: nao ha como reabrir la, entao se insiste aqui. */
    private Optional<String> repetirGravacao(FinalizarMassivaInputDTO input, RuntimeException causa) {
        log.error("COMMIT falhou com o protocolo {} ja finalizado na Voalle; repetindo", input.protocol(), causa);
        try {
            registrarFinalizadaNaVoalle(input);
            return Optional.empty();
        } catch (DataAccessException | TransactionException e) {
            log.error("Protocolo {} finalizado na Voalle e ainda aberto no MariaDB", input.protocol(), e);
            return Optional.of(COMMIT_FALHOU);
        }
    }

    private static MassivaOperacaoException naoFinalizada(VoalleException e) {
        return e.isResultadoDesconhecido()
                ? new MassivaOperacaoException(Codigo.VOALLE_SEM_CONFIRMACAO,
                "A Voalle não confirmou a operação (" + e.getMessage() + "). O status no Splitters foi mantido; "
                        + "confira no Elleven antes de repetir.", e)
                : new MassivaOperacaoException(Codigo.VOALLE_RECUSOU,
                "A Voalle recusou a operação: " + e.getMessage() + ". O status foi mantido nos dois sistemas.", e);
    }

    private void limparAfetados(Long protocol) {
        try {
            voalle.removerAfetados(protocol);
        } catch (VoalleException e) {
            log.warn("Afetados do protocolo {} nao foram limpos: {}", protocol, e.getMessage());
        }
    }
}
