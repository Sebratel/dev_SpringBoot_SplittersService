package br.com.sebratel.splitters.massiva.service;

import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaInputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO.FalhaDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO.InfraCancelDTO;
import br.com.sebratel.splitters.massiva.dto.FinalizarMassivaOutputDTO.MassivasLigadasDTO;
import br.com.sebratel.splitters.massiva.dto.ModoFinalizacao;
import br.com.sebratel.splitters.massiva.exceptions.MassivaOperacaoException;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import br.com.sebratel.splitters.massiva.repository.MassivaHistoryRepository;
import br.com.sebratel.splitters.massiva.repository.MassivaHistoryRepository.InfraLigada;
import br.com.sebratel.splitters.massiva.repository.MassivaHistoryRepository.MassivaLigada;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Encerramento/cancelamento pedido na tela, com as cascatas entre massiva e infra (MBA-1982). A massiva pedida
 * ja foi finalizada quando as cascatas rodam: falha nelas vira aviso e pendencia, nunca erro.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EncerramentoMassivaService {

    static final String PENDENCIA_INFRA = "massiva_para_infra";
    private static final int MAX_DESCRICAO = 4000;

    private final FinalizacaoMassivaService finalizacao;
    private final FinalizacaoVoalleService finalizacaoVoalle;
    private final MassivaHistoryRepository repository;

    public FinalizarMassivaOutputDTO executar(FinalizarMassivaInputDTO input) {
        Optional<String> aviso = finalizacao.finalizar(input);
        InfraCancelDTO infra = input.mode() == ModoFinalizacao.CANCELAR ? cancelarInfra(input) : null;
        MassivasLigadasDTO ligadas = finalizarMassivasDaInfra(input);
        registrarNasGmuds(input, ligadas);
        return new FinalizarMassivaOutputDTO(true, aviso.orElse(null), infra, ligadas);
    }

    /** A infra e 1 por evento: so e cancelada junto com a ultima massiva aberta que depende dela. */
    private InfraCancelDTO cancelarInfra(FinalizarMassivaInputDTO input) {
        InfraLigada infra = null;
        List<Long> outras;
        try {
            infra = repository.buscarInfra(input.protocol()).orElse(null);
            if (infra == null) {
                return null;
            }
            outras = repository.buscarAbertasDaInfra(infra.assignmentId()).stream()
                    .map(MassivaLigada::protocol)
                    .filter(protocolo -> !protocolo.equals(input.protocol()))
                    .toList();
        } catch (DataAccessException e) {
            log.warn("Nao foi possivel conferir a infra da massiva {}", input.protocol(), e);
            Long protocolo = infra == null ? null : infra.protocol();
            return new InfraCancelDTO(protocolo, false, "falha ao consultar o banco do Splitters", true, null, null);
        }
        if (!outras.isEmpty()) {
            return new InfraCancelDTO(infra.protocol(), true, null, null, true, outras);
        }
        String texto = limitar("Cancelado junto com a massiva " + input.protocol() + ": " + input.description());
        try {
            finalizacaoVoalle.finalizar(infra.assignmentId(), ModoFinalizacao.CANCELAR, texto);
            return new InfraCancelDTO(infra.protocol(), true, null, null, null, null);
        } catch (VoalleException e) {
            log.warn("Massiva {} cancelada, mas a infra {} nao: {}", input.protocol(), infra.protocol(), e.getMessage());
            registrarPendencia(PENDENCIA_INFRA, input.protocol(), infra.protocol(), infra.assignmentId(), texto,
                    input.mode(), e);
            return new InfraCancelDTO(infra.protocol(), false, e.getMessage(), null, null, null);
        }
    }

    /** Quando o protocolo finalizado e a INFRA de massivas abertas, elas vao junto. */
    private MassivasLigadasDTO finalizarMassivasDaInfra(FinalizarMassivaInputDTO input) {
        List<MassivaLigada> ligadas;
        try {
            ligadas = repository.buscarAbertasDaInfra(input.assignmentId()).stream()
                    .filter(m -> m.assignmentId() != null && !m.assignmentId().equals(input.assignmentId()))
                    .toList();
        } catch (DataAccessException e) {
            log.warn("Nao foi possivel buscar as massivas da infra {}", input.protocol(), e);
            return new MassivasLigadasDTO(List.of(), List.of(new FalhaDTO(null, "falha ao consultar o banco")));
        }
        if (ligadas.isEmpty()) {
            return null;
        }
        String texto = limitar(input.mode().verbo() + " junto com a infra " + input.protocol() + ": "
                + input.description());
        List<Long> finalizadas = new ArrayList<>();
        List<FalhaDTO> falhas = new ArrayList<>();
        for (MassivaLigada massiva : ligadas) {
            try {
                finalizacao.finalizar(input.paraCascata(massiva.protocol(), massiva.assignmentId(), texto));
                finalizadas.add(massiva.protocol());
            } catch (MassivaOperacaoException e) {
                log.warn("Infra {} finalizada, mas a massiva {} nao", input.protocol(), massiva.protocol(), e);
                falhas.add(new FalhaDTO(massiva.protocol(), e.getMessage()));
                registrarPendencia(AberturaMassivaService.PENDENCIA_MASSIVA, input.protocol(), massiva.protocol(),
                        massiva.assignmentId(), texto, input.mode(), e);
            }
        }
        return new MassivasLigadasDTO(finalizadas, falhas);
    }

    private void registrarPendencia(String tipo, Long origem, Long alvo, Long alvoAssignment, String texto,
                                    ModoFinalizacao modo, RuntimeException erro) {
        try {
            repository.registrarPendencia(tipo, origem, alvo, alvoAssignment, texto, modo, erro.getMessage());
        } catch (DataAccessException e) {
            log.error("Pendencia {} do assignment {} nao pode ser registrada", tipo, alvoAssignment, e);
        }
    }

    private void registrarNasGmuds(FinalizarMassivaInputDTO input, MassivasLigadasDTO ligadas) {
        List<Long> protocolos = new ArrayList<>(List.of(input.protocol()));
        if (ligadas != null) {
            protocolos.addAll(ligadas.cancelled());
        }
        try {
            protocolos.forEach(p -> repository.registrarEventoNasGmuds(p, input.mode(), input.closedBy()));
        } catch (DataAccessException e) {
            log.warn("Evento nao registrado nas GMUDs ligadas a {}", protocolos, e);
        }
    }

    private static String limitar(String texto) {
        return texto.substring(0, Math.min(MAX_DESCRICAO, texto.length()));
    }
}
