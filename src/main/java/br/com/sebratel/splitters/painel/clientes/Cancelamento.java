package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.support.Valores;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record Cancelamento(String contrato, Instant em, String motivo, String pontoDeAcesso, String splitter, String cidade) {

    static List<Cancelamento> ler(List<Map<String, Object>> linhas) {
        List<Cancelamento> cancelamentos = new ArrayList<>();
        for (Map<String, Object> l : linhas) {
            Instant em = Valores.lerData(Valores.texto(l.get("canceled_at")));
            if (em != null) {
                cancelamentos.add(new Cancelamento(Valores.textoOuNulo(l.get("contract_id")), em,
                        Valores.texto(l.get("motive")), Valores.texto(l.get("access_point")),
                        Valores.texto(l.get("splitter_title")), Valores.texto(l.get("city"))));
            }
        }
        return cancelamentos;
    }

    /** Um por contrato, o mais recente. Sem contrato, cada linha conta. */
    static List<Cancelamento> ultimoPorContrato(List<Cancelamento> todos) {
        Map<String, Cancelamento> unicos = new LinkedHashMap<>();
        for (int i = 0; i < todos.size(); i++) {
            Cancelamento c = todos.get(i);
            unicos.merge(c.contrato() == null ? "linha-" + i : c.contrato(), c,
                    (antigo, novo) -> novo.em().isAfter(antigo.em()) ? novo : antigo);
        }
        return new ArrayList<>(unicos.values());
    }

    CategoriaCancelamento categoria() {
        return CategoriaCancelamento.de(motivo);
    }

    String mes() {
        return Valores.parede(em).toString().substring(0, 7);
    }
}
