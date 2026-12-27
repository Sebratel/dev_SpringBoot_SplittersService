package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.support.Resposta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Cancelamentos somados por uma chave (cidade, splitter, mes...), com a divisao por categoria. */
class ContagemPorArea {

    private static final String TOTAL = "total";
    private static final int MAX_ACUMULADO = 20;
    private static final int MAIORES = 5;

    private final Map<String, Map<String, Object>> areas = new LinkedHashMap<>();

    void somar(String chave, CategoriaCancelamento categoria, Map<String, Object> extras) {
        Map<String, Object> area = areas.computeIfAbsent(chave, c -> {
            Map<String, Object> nova = Resposta.mapa("key", c, TOTAL, 0L);
            nova.putAll(CategoriaCancelamento.zeradas());
            nova.putAll(extras);
            return nova;
        });
        area.merge(TOTAL, 1L, (a, b) -> (Long) a + (Long) b);
        area.merge(categoria.chave(), 1L, (a, b) -> (Long) a + (Long) b);
    }

    private static long rede(Map<String, Object> area) {
        return (Long) area.get(CategoriaCancelamento.REDE.chave());
    }

    private static long total(Map<String, Object> area) {
        return (Long) area.get(TOTAL);
    }

    List<Map<String, Object>> porRede() {
        return areas.values().stream().sorted(Comparator.comparingLong(ContagemPorArea::rede)
                .thenComparingLong(ContagemPorArea::total).reversed()).toList();
    }

    List<Map<String, Object>> porTotal() {
        return areas.values().stream().sorted(Comparator.comparingLong(ContagemPorArea::total).reversed()).toList();
    }

    List<Map<String, Object>> porChave() {
        return areas.values().stream().sorted(Comparator.comparing(a -> (String) a.get("key"))).toList();
    }

    /** Quantas areas concentram 80% da perda por rede. */
    Map<String, Object> concentracao() {
        List<Map<String, Object>> comPerda = porRede().stream().filter(area -> rede(area) > 0).toList();
        long total = comPerda.stream().mapToLong(ContagemPorArea::rede).sum();
        List<Map<String, Object>> acumulado = new ArrayList<>();
        int areasAte80 = 0;
        long soma = 0;
        long maiores = 0;
        for (int i = 0; i < comPerda.size(); i++) {
            Map<String, Object> area = comPerda.get(i);
            if (soma < total * 0.8) {
                areasAte80++;
            }
            soma += rede(area);
            if (i < MAIORES) {
                maiores = soma;
            }
            if (i < MAX_ACUMULADO) {
                acumulado.add(Resposta.mapa("key", area.get("key"), "rede", rede(area),
                        "cumPct", Math.round(100.0 * soma / total)));
            }
        }
        return Resposta.mapa("redeTotal", total, "totalAreas", comPerda.size(), "areasFor80pct", areasAte80,
                "top5Share", total == 0 ? 0 : Math.round(100.0 * maiores / total), "cumulative", acumulado);
    }
}
