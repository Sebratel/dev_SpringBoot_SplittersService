package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Massiva;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Cruza os clientes gravados na abertura da massiva com o estado atual das ONUs. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SinalAfetadosService {

    private static final int MAX_MASSIVAS = 80;
    private static final String DESCONHECIDA = "unknown";

    private final HistoricoLeituraRepository historico;
    private final BancoOnu onu;
    private final ConsultaPostgres erp;

    private record Afetados(long massivaId, List<String> pppoes) {
    }

    /** Conta e grava na massiva quantos seguem sem sinal. */
    public Map<String, Object> verificar(JsonNode corpo, String operador) {
        // Sem o banco de ONU gravaria "0 sem sinal" sem ter olhado.
        onu.exigirConfigurado();
        Afetados afetados = afetados(corpo);
        Map<String, Long> porSituacao = new HashMap<>();
        for (Map<String, Object> linha : onu.listar(SqlPainel.ler("afetados-situacao"), afetados.pppoes())) {
            porSituacao.put(Valores.texto(linha.get("bucket")), Valores.inteiro(linha.get("count")));
        }
        long semSinal = porSituacao.getOrDefault("offline", 0L);
        long atenuados = porSituacao.getOrDefault("degraded", 0L);
        int total = afetados.pppoes().size();
        historico.gravarVerificacao(afetados.massivaId(), total, semSinal, atenuados, operador);
        return Resposta.mapa("total", total, "stillOffline", semSinal, "stillDegraded", atenuados,
                "checkedAt", Valores.agoraIso());
    }

    /** Quem ainda nao voltou, com nome e telefone. */
    public Map<String, Object> listar(JsonNode corpo) {
        List<String> pppoes = afetados(corpo).pppoes();
        Map<String, Map<String, Object>> sinais = situacoes(pppoes);
        Map<String, Map<String, Object>> contatos = contatos(pppoes);
        List<Map<String, Object>> semSinal = pppoes.stream().map(pppoe -> {
            Map<String, Object> sinal = sinais.getOrDefault(pppoe, Map.of());
            Map<String, Object> contato = contatos.getOrDefault(pppoe.trim(), Map.of());
            return Resposta.mapa("pppoe", pppoe,
                    "name", Valores.textoOuNulo(contato.get("name")),
                    "phone", Valores.textoOuNulo(contato.get("phone")),
                    "contract", Valores.textoOuNulo(contato.get("contract")),
                    "bucket", sinal.getOrDefault("bucket", DESCONHECIDA),
                    "rxPower", Valores.numeroOuNulo(sinal.get("rx_power")),
                    "recovered", false);
        }).filter(cliente -> !"online".equals(cliente.get("bucket"))).toList();
        return Resposta.mapa("total", pppoes.size(), "recovered", pppoes.size() - semSinal.size(),
                "notRecoveredCount", semSinal.size(), "notRecovered", semSinal, "checkedAt", Valores.agoraIso());
    }

    /** Total e recuperados de varias massivas, com uma consulta so ao banco de ONU. */
    public Map<Long, Map<String, Object>> progresso(JsonNode corpo) {
        Map<Long, List<String>> porProtocolo = new LinkedHashMap<>();
        Set<String> todos = new LinkedHashSet<>();
        int lidas = 0;
        for (JsonNode item : corpo.path("items")) {
            Long protocolo = Valores.idPositivo(item.path("protocol"));
            if (lidas++ >= MAX_MASSIVAS || protocolo == null) {
                continue;
            }
            Massiva massiva = historico.localizar(protocolo, Valores.idPositivo(item.path("assignmentId")));
            List<String> pppoes = massiva == null ? List.of() : historico.pppoesAfetados(massiva.id());
            porProtocolo.put(protocolo, pppoes);
            todos.addAll(pppoes);
        }
        Set<String> comSinal = new HashSet<>();
        situacoes(List.copyOf(todos)).forEach((pppoe, linha) -> {
            if ("online".equals(linha.get("bucket"))) {
                comSinal.add(pppoe);
            }
        });
        Map<Long, Map<String, Object>> progresso = new LinkedHashMap<>();
        porProtocolo.forEach((protocolo, pppoes) -> progresso.put(protocolo, Resposta.mapa("total", pppoes.size(),
                "recovered", pppoes.stream().filter(comSinal::contains).count())));
        return progresso;
    }

    private Afetados afetados(JsonNode corpo) {
        Massiva massiva = historico.localizar(Valores.idPositivo(corpo.path("protocol")),
                Valores.idPositivo(corpo.path("assignmentId")));
        List<String> pppoes = massiva == null ? List.of() : historico.pppoesAfetados(massiva.id());
        if (pppoes.isEmpty()) {
            throw new PainelException(Codigo.NAO_ENCONTRADO, "Nenhum cliente afetado registrado localmente para esta"
                    + " massiva. Só funciona para massivas abertas depois desta funcionalidade entrar no ar.");
        }
        return new Afetados(massiva.id(), pppoes);
    }

    private Map<String, Map<String, Object>> situacoes(List<String> pppoes) {
        Map<String, Map<String, Object>> porPppoe = new HashMap<>();
        if (onu.configurado() && !pppoes.isEmpty()) {
            onu.listar(SqlPainel.ler("afetados-sinal"), pppoes)
                    .forEach(linha -> porPppoe.put(Valores.texto(linha.get("pppoe")), linha));
        }
        return porPppoe;
    }

    private Map<String, Map<String, Object>> contatos(List<String> pppoes) {
        Map<String, Map<String, Object>> porPppoe = new HashMap<>();
        try {
            erp.listar(SqlPainel.ler("afetados-contato"), pppoes)
                    .forEach(linha -> porPppoe.putIfAbsent(Valores.texto(linha.get("pppoe")), linha));
        } catch (DataAccessException e) {
            log.warn("Nome e telefone dos afetados nao consultados no ERP", e);
        }
        return porPppoe;
    }
}
