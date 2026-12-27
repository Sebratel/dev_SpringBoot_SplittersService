package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Classificacao;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Massiva;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Consultas ao historico de massivas e a correcao da classificacao depois do encerramento. */
@Service
@RequiredArgsConstructor
public class HistoricoLeituraService {

    private static final String SEPARADORES = "[,;]+";
    private static final int LIMITE_PADRAO = 3_000;
    private static final int MESES_MAXIMO = 24;

    private final HistoricoLeituraRepository repository;
    private final ConsultaPostgres erp;

    public List<Map<String, Object>> listar(Map<String, String> query) {
        String status = Valores.texto(query.get("status")).toLowerCase(Locale.ROOT);
        Integer limite = Valores.lerInteiro(query.get("limit"));
        return repository.listar(List.of("aberta", "encerrada").contains(status) ? status : null,
                Valores.lerData(query.get("startDate")), Valores.lerData(query.get("endDate")),
                limite == null || limite <= 0 ? LIMITE_PADRAO : limite);
    }

    public List<Map<String, Object>> tempoMedioPorMes(String meses) {
        return repository.tempoMedioPorMes(Math.min(MESES_MAXIMO, Valores.inteiroPositivo(meses, 6)));
    }

    public List<Map<String, Object>> estatisticas(String csv) {
        List<String> codigos = Valores.csv(csv);
        return estatisticas(codigos, repository.estatisticas(codigos, null, null));
    }

    public List<Map<String, Object>> tendencias(String csv) {
        List<String> codigos = Valores.csv(csv);
        Map<String, TendenciaSplitter> tendencias = repository.tendencias(codigos);
        return codigos.stream().map(codigo -> {
            TendenciaSplitter t = tendencias.getOrDefault(codigo, TendenciaSplitter.VAZIA);
            return Resposta.mapa("splitterCode", codigo, "label", t.label(),
                    "currentUsagePercent", t.currentUsagePercent(), "delta7d", t.delta7d(),
                    "delta30d", t.delta30d(), "capturedAt", t.capturedAt());
        }).toList();
    }

    public Map<String, Object> tendenciasEMassivas(String csv, String inicio, String fim) {
        List<String> codigos = Valores.csv(csv);
        return Resposta.mapa("success", true, "trends", tendencias(csv), "massiva", estatisticas(codigos,
                repository.estatisticas(codigos, Valores.lerData(inicio), Valores.lerData(fim))));
    }

    private static List<Map<String, Object>> estatisticas(List<String> codigos, Map<String, EstatisticaMassiva> lidas) {
        return codigos.stream().map(codigo -> {
            EstatisticaMassiva e = lidas.getOrDefault(codigo, EstatisticaMassiva.VAZIA);
            return Resposta.mapa("splitterCode", codigo, "totalTickets", e.totalTickets(),
                    "openTickets", e.openTickets(), "closedTickets", e.closedTickets(),
                    "affectedClientsTotal", e.affectedClientsTotal(), "latestOpenedAt", e.latestOpenedAt());
        }).toList();
    }

    public Map<String, Object> totaisDoPeriodo(JsonNode corpo) {
        List<String> codigos = Valores.textos(corpo.path("splitterCodes"));
        boolean todas = "all_linked".equals(Valores.texto(corpo.path("scope")));
        return repository.totaisDoPeriodo(todas ? null : codigos == null ? List.of() : codigos,
                data(corpo, "openedAtFrom"), data(corpo, "openedAtTo"));
    }

    public List<Map<String, Object>> splittersPorMassiva(JsonNode corpo) {
        return repository.splittersPorMassiva(data(corpo, "openedAtFrom"), data(corpo, "openedAtTo"));
    }

    public List<Map<String, Object>> recorrenciaPorTurno(JsonNode corpo) {
        return repository.recorrenciaPorTurno(data(corpo, "openedAtFrom"), data(corpo, "openedAtTo"));
    }

    private static Instant data(JsonNode corpo, String campo) {
        return Valores.lerData(Valores.texto(corpo.path(campo)));
    }

    public List<String> splittersComMassivaAberta() {
        return repository.splittersComMassivaAberta();
    }

    /** Splitters do filtro "com massiva aberta": os informados, os dos protocolos e os dos pontos de acesso. */
    public Collection<String> splittersDoFiltro(Map<String, String> query) {
        TreeSet<String> codigos = new TreeSet<>(Valores.ordemAlfabetica().thenComparing(String::compareTo));
        codigos.addAll(Valores.csv(query.get("ticketSplitterCodes"), SEPARADORES));
        List<Long> protocolos = new ArrayList<>();
        for (String item : Valores.csv(query.get("protocols"), SEPARADORES)) {
            Integer protocolo = Valores.lerInteiro(item);
            if (protocolo != null && protocolo > 0) {
                protocolos.add(protocolo.longValue());
            }
        }
        codigos.addAll(repository.splittersDosProtocolos(protocolos));
        List<String> pontosDeAcesso = Valores.csv(query.get("apCodes"), SEPARADORES);
        if (!pontosDeAcesso.isEmpty()) {
            erp.listar(SqlPainel.ler("splitters-por-ponto-de-acesso"), pontosDeAcesso)
                    .forEach(linha -> codigos.add(Valores.texto(linha.get("splitterCode"))));
        }
        return codigos;
    }

    public List<Map<String, Object>> verificacoesComProblema(String limite) {
        return repository.verificacoesComProblema(Valores.inteiroPositivo(limite, 20));
    }

    public Map<String, Object> classificar(JsonNode corpo, String operador) {
        Massiva massiva = repository.localizar(Valores.idPositivo(corpo.path("protocol")),
                Valores.idPositivo(corpo.path("assignmentId")));
        if (massiva == null) {
            throw new PainelException(Codigo.NAO_ENCONTRADO, "Massiva não encontrada no histórico local.");
        }
        int atualizadas = "encerrada".equals(massiva.status()) ? repository.classificar(massiva.id(),
                new Classificacao(Valores.textoOuNulo(corpo.path("tipoIncidente")),
                        Valores.textoOuNulo(corpo.path("impacto")), Valores.textoOuNulo(corpo.path("area")),
                        Valores.textoOuNulo(corpo.path("tecnologia")),
                        Valores.textoOuNulo(corpo.path("classificacao")), Valores.textoOuNulo(corpo.path("cnl"))),
                operador) : 0;
        if (atualizadas == 0) {
            throw new PainelException(Codigo.ESTADO_INVALIDO,
                    "Só é possível editar a classificação de uma massiva já encerrada.");
        }
        return Resposta.mapa("configured", true, "updated", atualizadas);
    }
}
