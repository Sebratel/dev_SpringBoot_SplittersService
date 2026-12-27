package br.com.sebratel.splitters.painel.onu;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.support.CacheTemporario;
import br.com.sebratel.splitters.painel.support.CacheTemporario.Resultado;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Saude de sinal da rede inteira. Caro de calcular (cerca de 200 mil ONUs), por isso fica um minuto em cache. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResumoRedeOnuService {

    private static final Set<String> SEM_SINAL = Set.of("down", "offline", "power_fail", "loss_signal", "inactive");
    private static final List<String> FAIXAS = List.of("-40 a -35", "-35 a -30", "-30 a -25", "-25 a -20",
            "-20 a -15", "-15 a -10", "-10 a -5", "-5 a 0");
    private static final int MAX_OLTS = 30;
    private static final int MAX_PIORES = 25;
    private static final int MAX_MARCADORES = 2_000;
    private static final double SINAL_CRITICO = -28;
    private static final int MORNA = 60;
    private static final int QUENTE = 70;

    private final BancoOnu banco;
    private final CacheTemporario<String, Map<String, Object>> cache = new CacheTemporario<>(Duration.ofMinutes(1));

    public Resultado<Map<String, Object>> resumo(boolean forcar) {
        banco.exigirConfigurado();
        return cache.obter("", forcar, this::montar);
    }

    private Map<String, Object> montar() {
        // Os totais saem da quebra por OLT: se ela falhar, nao ha resumo. O restante e complemento.
        List<Map<String, Object>> olts = banco.listar(SqlPainel.ler("onu-resumo-olt")).stream()
                .map(ResumoRedeOnuService::olt).toList();
        long online = somar(olts, "online");
        long atenuadas = somar(olts, "degraded");
        long semSinal = somar(olts, "offline");
        long semDado = somar(olts, "unknown");
        Map<String, Object> resumo = Resposta.mapa(
                "generatedAt", Valores.agoraIso(),
                "totals", Resposta.mapa("total", online + atenuadas + semSinal + semDado, "online", online,
                        "degraded", atenuadas, "offline", semSinal, "noData", semDado,
                        "criticalSignal", somar(olts, "critical")),
                "signalStats", distribuicao(),
                "temperature", temperatura(),
                "oltCount", olts.size(),
                "oltBreakdown", olts.stream().filter(olt -> Valores.inteiro(olt.get("monitored")) > 0)
                        .sorted(Comparator.comparingLong(ResumoRedeOnuService::comProblema)
                                .thenComparingDouble(olt -> Valores.numero(olt.get("problemRate"))).reversed())
                        .limit(MAX_OLTS).toList(),
                "histogram", histograma(),
                "worst", piores());
        incluirMapa(resumo);
        return resumo;
    }

    private List<Map<String, Object>> complemento(String sql) {
        try {
            return banco.listar(SqlPainel.ler(sql));
        } catch (DataAccessException e) {
            log.error("Resumo de ONU segue sem {}", sql, e);
            return List.of();
        }
    }

    private Map<String, Object> primeira(String sql) {
        List<Map<String, Object>> linhas = complemento(sql);
        return linhas.isEmpty() ? Map.of() : linhas.getFirst();
    }

    private static Map<String, Object> olt(Map<String, Object> l) {
        long online = Valores.inteiro(l.get("online"));
        long atenuadas = Valores.inteiro(l.get("degraded"));
        long semSinal = Valores.inteiro(l.get("offline"));
        long monitoradas = online + atenuadas + semSinal;
        return Resposta.mapa("olt", l.get("olt"), "total", Valores.inteiro(l.get("total")), "online", online,
                "degraded", atenuadas, "offline", semSinal, "unknown", Valores.inteiro(l.get("unknown")),
                "critical", Valores.inteiro(l.get("critical")), "monitored", monitoradas,
                "problemRate", monitoradas > 0 ? (double) (semSinal + atenuadas) / monitoradas : 0,
                "offlineRate", monitoradas > 0 ? (double) semSinal / monitoradas : 0);
    }

    private static long comProblema(Map<String, Object> olt) {
        return Valores.inteiro(olt.get("offline")) + Valores.inteiro(olt.get("degraded"));
    }

    private static long somar(List<Map<String, Object>> olts, String campo) {
        return olts.stream().mapToLong(olt -> Valores.inteiro(olt.get(campo))).sum();
    }

    private Map<String, Object> distribuicao() {
        Map<String, Object> l = primeira("onu-resumo-sinal");
        return Resposta.mapa("sampled", Valores.inteiro(l.get("n")), "avg", Valores.numeroOuNulo(l.get("avg")),
                "p10", Valores.numeroOuNulo(l.get("p10")), "p50", Valores.numeroOuNulo(l.get("p50")),
                "p90", Valores.numeroOuNulo(l.get("p90")));
    }

    private Map<String, Object> temperatura() {
        Map<String, Object> l = primeira("onu-resumo-temperatura");
        return Resposta.mapa("sampled", Valores.inteiro(l.get("n")), "warm", Valores.inteiro(l.get("warm")),
                "hot", Valores.inteiro(l.get("hot")), "avg", Valores.numeroOuNulo(l.get("avg")),
                "max", Valores.numeroOuNulo(l.get("max")), "warmThreshold", MORNA, "hotThreshold", QUENTE,
                "hottest", complemento("onu-resumo-quentes").stream().map(r -> Resposta.mapa(
                                "username", r.get("pppoe_username"),
                                "oltHostname", OnuService.limpar(r.get("olt")),
                                "temperature", Valores.numeroOuNulo(r.get("temperature")),
                                "rxPower", Valores.numeroOuNulo(r.get("rx_power"))))
                        .filter(r -> r.get("temperature") != null)
                        .sorted(Comparator.comparingDouble(
                                (Map<String, Object> r) -> Valores.numero(r.get("temperature"))).reversed())
                        .limit(MAX_PIORES).toList());
    }

    private List<Map<String, Object>> histograma() {
        long[] contagem = new long[FAIXAS.size()];
        for (Map<String, Object> l : complemento("onu-resumo-histograma")) {
            int faixa = (int) Valores.inteiro(l.get("b"));
            if (faixa >= 1 && faixa <= contagem.length) {
                contagem[faixa - 1] = Valores.inteiro(l.get("n"));
            }
        }
        List<Map<String, Object>> faixas = new ArrayList<>();
        for (int i = 0; i < contagem.length; i++) {
            faixas.add(Resposta.mapa("label", FAIXAS.get(i), "count", contagem[i],
                    "band", i <= 1 ? "critical" : i == 2 ? "warning" : "ok"));
        }
        return faixas;
    }

    private List<Map<String, Object>> piores() {
        return complemento("onu-resumo-piores").stream().map(l -> Resposta.mapa(
                        "username", l.get("pppoe_username"),
                        "oltHostname", OnuService.limpar(l.get("olt")),
                        "rxPower", Valores.numeroOuNulo(l.get("rx_power")),
                        "oltOnuStatus", OnuService.limpar(l.get("olt_onu_status")),
                        "rxGood", OnuService.limpar(l.get("rx_good"))))
                .filter(l -> l.get("rxPower") != null)
                .sorted(Comparator.comparingDouble(l -> Valores.numero(l.get("rxPower"))))
                .limit(MAX_PIORES).toList();
    }

    /** Atenuadas viram mancha de calor; sem sinal e criticas viram marcador clicavel. */
    private void incluirMapa(Map<String, Object> resumo) {
        List<List<Double>> calor = new ArrayList<>();
        List<Map<String, Object>> marcadores = new ArrayList<>();
        for (Map<String, Object> l : complemento("onu-resumo-mapa")) {
            Double lat = Valores.numeroOuNulo(l.get("latitude"));
            Double lng = Valores.numeroOuNulo(l.get("longitude"));
            if (lat == null || lng == null || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
                continue;
            }
            Double sinal = Valores.numeroOuNulo(l.get("rx_power"));
            boolean caida = sinal != null && sinal == 0
                    || SEM_SINAL.contains(Valores.texto(l.get("calculated_status")).toLowerCase(Locale.ROOT));
            boolean critica = sinal != null && sinal <= SINAL_CRITICO;
            if (!caida && !critica) {
                double peso = sinal == null ? 0.3 : Math.clamp((Math.abs(sinal) - 25) / 15, 0.3, 1);
                calor.add(List.of(lat, lng, Valores.arredondar(peso, 2)));
            } else if (marcadores.size() < MAX_MARCADORES) {
                marcadores.add(Resposta.mapa("lat", Valores.arredondar(lat, 6), "lng", Valores.arredondar(lng, 6),
                        "kind", caida ? "offline" : "critical", "username", l.get("pppoe_username"),
                        "oltHostname", OnuService.limpar(l.get("olt")), "rxPower", sinal));
            }
        }
        resumo.put("heatPoints", calor);
        resumo.put("problemMarkers", marcadores);
    }
}
