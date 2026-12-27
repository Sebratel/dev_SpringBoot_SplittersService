package br.com.sebratel.splitters.painel.onu;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.integracoes.GeoGridClient;
import br.com.sebratel.splitters.painel.support.CacheTemporario;
import br.com.sebratel.splitters.painel.support.CacheTemporario.Resultado;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Sinal das ONUs agrupado por splitter, com o sinal projetado no GeoGrid quando disponivel. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResumoSplitterOnuService {

    private static final int REGISTROS_MINIMO = 100;
    private static final int REGISTROS_FOLGA = 20;

    private final ConsultaPostgres erp;
    private final BancoOnu banco;
    private final GeoGridClient geoGrid;
    private final CacheTemporario<String, Map<String, Map<String, Object>>> cache =
            new CacheTemporario<>(Duration.ofMinutes(1));

    private static final class Soma {
        private long total;
        private final Map<String, Long> porSituacao = new HashMap<>();
        private double sinal;
        private long medidas;

        void incluir(String situacao, Double rx) {
            total++;
            porSituacao.merge(situacao, 1L, Long::sum);
            if (rx != null && rx < 0) {
                sinal += rx;
                medidas++;
            }
        }

        Map<String, Object> resposta(String titulo) {
            return Resposta.mapa("title", titulo, "total", total,
                    "online", porSituacao.getOrDefault("online", 0L),
                    "degraded", porSituacao.getOrDefault("degraded", 0L),
                    "offline", porSituacao.getOrDefault("offline", 0L),
                    "avgRxPower", medidas == 0 ? null : Valores.arredondar(sinal / medidas, 1),
                    "projectedRxPower", null);
        }
    }

    public Resultado<Map<String, Map<String, Object>>> resumo(boolean forcar) {
        banco.exigirConfigurado();
        return cache.obter("", forcar, this::montar);
    }

    private Map<String, Map<String, Object>> montar() {
        Map<String, String> splitterPorUsuario = new HashMap<>();
        Map<String, String> tituloPorSplitter = new HashMap<>();
        for (Map<String, Object> l : erp.listar(SqlPainel.ler("onu-splitter-usuarios"))) {
            String codigo = Valores.texto(l.get("splitter_code"));
            splitterPorUsuario.put(Valores.texto(l.get("pppoe_username")), codigo);
            String titulo = Valores.texto(l.get("splitter_title"));
            if (!titulo.isEmpty()) {
                tituloPorSplitter.putIfAbsent(codigo, titulo);
            }
        }
        Map<String, Soma> somas = new LinkedHashMap<>();
        for (Map<String, Object> l : banco.listar(SqlPainel.ler("onu-splitter-situacao"))) {
            String codigo = splitterPorUsuario.get(Valores.texto(l.get("pppoe_username")));
            if (codigo != null && !codigo.isEmpty()) {
                somas.computeIfAbsent(codigo, c -> new Soma())
                        .incluir(Valores.texto(l.get("bucket")), Valores.numeroOuNulo(l.get("rx_power")));
            }
        }
        Map<String, Map<String, Object>> resumo = new LinkedHashMap<>();
        somas.forEach((codigo, soma) -> resumo.put(codigo, soma.resposta(tituloPorSplitter.get(codigo))));
        incluirSinalProjetado(resumo);
        return resumo;
    }

    /** O sinal projetado e igual em toda a fibra: basta procurar um cliente por splitter. */
    private void incluirSinalProjetado(Map<String, Map<String, Object>> resumo) {
        if (!geoGrid.configurado()) {
            return;
        }
        Map<String, String> splitterPorNome = new LinkedHashMap<>();
        for (Map<String, Object> l : erp.listar(SqlPainel.ler("onu-splitter-clientes"))) {
            String nome = nomeGeoGrid(l.get("client_name"));
            String codigo = Valores.texto(l.get("splitter_code"));
            // A API recebe os nomes separados por virgula: nome com virgula viraria dois.
            if (!nome.isEmpty() && !nome.contains(",") && resumo.containsKey(codigo)) {
                splitterPorNome.put(nome, codigo);
            }
        }
        if (splitterPorNome.isEmpty()) {
            return;
        }
        try {
            JsonNode resposta = geoGrid.atendimentos(String.join(",", splitterPorNome.keySet()), 1,
                    Math.max(REGISTROS_MINIMO, splitterPorNome.size() + REGISTROS_FOLGA));
            for (JsonNode registro : resposta.path("registros")) {
                Map<String, Object> splitter =
                        resumo.get(splitterPorNome.get(nomeGeoGrid(registro.path("nome").asText())));
                Double projetado = potenciaFinal(registro);
                if (splitter != null && projetado != null) {
                    splitter.put("projectedRxPower", projetado);
                }
            }
        } catch (PainelException e) {
            log.warn("Resumo por splitter sem sinal projetado: {}", e.getMessage());
        }
    }

    private static Double potenciaFinal(JsonNode registro) {
        for (JsonNode atendimento : registro.path("atendimentos")) {
            JsonNode potencia = atendimento.path("potencia").path("potenciaFinal");
            if (potencia.isNumber()) {
                return potencia.asDouble();
            }
        }
        return null;
    }

    private static String nomeGeoGrid(Object nome) {
        return Valores.semAcento(Valores.texto(nome).toUpperCase(Locale.ROOT)).replaceAll("\\s+", " ").trim();
    }
}
