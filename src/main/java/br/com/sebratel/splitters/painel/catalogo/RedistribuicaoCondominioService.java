package br.com.sebratel.splitters.painel.catalogo;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Clientes de predio ligados num splitter de outro andar quando ha um mais perto, no mesmo bloco, com porta livre. */
@Service
@RequiredArgsConstructor
public class RedistribuicaoCondominioService {

    private static final String SPLITTER_SEM_ANDAR = "splitter_sem_andar";
    private static final String CLIENTE_SEM_COMPLEMENTO = "cliente_sem_complemento";

    private final ConsultaPostgres erp;

    private record Splitter(String codigo, String titulo, long livres, String condominio, String bloco, Integer andar,
                            String cidade, String site) {

        static Splitter de(Map<String, Object> linha) {
            Object titulo = linha.get("splitter_title");
            return new Splitter(Valores.texto(linha.get("splitter_code")), Valores.texto(titulo),
                    Math.max(0, Valores.inteiro(linha.get("out_ports")) - Valores.inteiro(linha.get("busy_count"))),
                    TituloSplitter.condominioSemAndar(linha.get("condo_name")), TituloSplitter.bloco(titulo),
                    TituloSplitter.andar(titulo), Valores.texto(linha.get("city")), Valores.texto(linha.get("site")));
        }

        boolean foraDaAnalise() {
            return TituloSplitter.residencia(titulo) || TituloSplitter.alcapao(titulo);
        }

        String grupo() {
            return condominio + "|||" + (bloco == null ? "__SEM_BLOCO__" : bloco);
        }
    }

    private record Oportunidade(int ganho, String condominio, Map<String, Object> resposta) {
    }

    private record Pendencia(String motivo, String condominio, Map<String, Object> resposta) {
    }

    public Map<String, Object> analisar() {
        List<Map<String, Object>> linhas = erp.listar(SqlPainel.ler("condominios"));
        Map<String, Splitter> splitters = new LinkedHashMap<>();
        for (Map<String, Object> linha : linhas) {
            Splitter splitter = Splitter.de(linha);
            if (!splitter.codigo().isEmpty()) {
                splitters.putIfAbsent(splitter.codigo(), splitter);
            }
        }
        Map<String, List<Splitter>> grupos = new HashMap<>();
        for (Splitter splitter : splitters.values()) {
            if (!splitter.foraDaAnalise()) {
                grupos.computeIfAbsent(splitter.grupo(), g -> new ArrayList<>()).add(splitter);
            }
        }
        grupos.values().removeIf(grupo -> grupo.size() < 2);

        List<Oportunidade> oportunidades = new ArrayList<>();
        List<Pendencia> pendencias = new ArrayList<>();
        Set<String> pendentes = new HashSet<>();
        int analisados = 0;
        for (Map<String, Object> linha : linhas) {
            Splitter atual = splitters.get(Valores.texto(linha.get("splitter_code")));
            if (Valores.texto(linha.get("client_name")).isEmpty() || atual == null || atual.foraDaAnalise()
                    || !grupos.containsKey(atual.grupo())) {
                continue;
            }
            analisados++;
            Integer andarCliente = TituloSplitter.andarDoComplemento(linha.get("complement"));
            if (andarCliente == null || atual.andar() == null) {
                if (pendentes.add(Valores.texto(linha.get("pppoe_user")))) {
                    pendencias.add(pendencia(linha, atual,
                            andarCliente == null ? CLIENTE_SEM_COMPLEMENTO : SPLITTER_SEM_ANDAR));
                }
                continue;
            }
            Oportunidade oportunidade = avaliar(linha, atual, andarCliente, grupos.get(atual.grupo()));
            if (oportunidade != null) {
                oportunidades.add(oportunidade);
            }
        }
        oportunidades.sort(Comparator.comparingInt(Oportunidade::ganho).reversed());
        pendencias.sort(Comparator.comparing((Pendencia p) -> !SPLITTER_SEM_ANDAR.equals(p.motivo()))
                .thenComparing(Pendencia::condominio, Valores.ordemAlfabetica()));
        return Resposta.mapa("success", true,
                "opportunities", oportunidades.stream().map(Oportunidade::resposta).toList(),
                "pendingFloorInfo", pendencias.stream().map(Pendencia::resposta).toList(),
                "stats", Resposta.mapa(
                        "condos", oportunidades.stream().map(Oportunidade::condominio).distinct().count(),
                        "splitters", splitters.size(), "clientsAnalyzed", analisados,
                        "opportunitiesFound", oportunidades.size(), "pendingCount", pendencias.size()));
    }

    private static Oportunidade avaliar(Map<String, Object> linha, Splitter atual, int andarCliente,
                                        List<Splitter> grupo) {
        String blocoCliente = TituloSplitter.bloco(linha.get("complement"));
        if (outroBloco(blocoCliente, atual)) {
            return null;
        }
        int distanciaAtual = Math.abs(andarCliente - atual.andar());
        int menor = distanciaAtual;
        Splitter melhor = null;
        for (Splitter candidato : grupo) {
            if (candidato.codigo().equals(atual.codigo()) || candidato.livres() <= 0 || candidato.andar() == null
                    || outroBloco(blocoCliente, candidato)) {
                continue;
            }
            int distancia = Math.abs(andarCliente - candidato.andar());
            if (distancia < menor) {
                menor = distancia;
                melhor = candidato;
            }
        }
        if (melhor == null) {
            return null;
        }
        int ganho = distanciaAtual - menor;
        Map<String, Object> sugerido = splitter(melhor);
        sugerido.put("availablePorts", melhor.livres());
        return new Oportunidade(ganho, atual.condominio(), Resposta.mapa(
                "client", Resposta.mapa(
                        "name", Valores.texto(linha.get("client_name")),
                        "pppoeUser", Valores.texto(linha.get("pppoe_user")),
                        "complement", Valores.texto(linha.get("complement")),
                        "floor", andarCliente, "block", blocoCliente,
                        "street", Valores.texto(linha.get("client_street")),
                        "number", Valores.texto(linha.get("client_number")),
                        "phone", Valores.texto(linha.get("client_phone")),
                        "connectionId", linha.get("connection_id")),
                "currentSplitter", splitter(atual),
                "suggestedSplitter", sugerido,
                "floorDifference", Resposta.mapa("current", distanciaAtual, "suggested", menor, "improvement", ganho),
                "condoName", atual.condominio(), "city", atual.cidade(), "site", atual.site()));
    }

    private static boolean outroBloco(String blocoCliente, Splitter splitter) {
        return blocoCliente != null && splitter.bloco() != null && !blocoCliente.equals(splitter.bloco());
    }

    private static Map<String, Object> splitter(Splitter s) {
        return Resposta.mapa("code", s.codigo(), "title", s.titulo(), "floor", s.andar(), "block", s.bloco());
    }

    private static Pendencia pendencia(Map<String, Object> linha, Splitter atual, String motivo) {
        return new Pendencia(motivo, atual.condominio(), Resposta.mapa(
                "client", Resposta.mapa(
                        "name", Valores.texto(linha.get("client_name")),
                        "pppoeUser", Valores.texto(linha.get("pppoe_user")),
                        "complement", Valores.texto(linha.get("complement")),
                        "phone", Valores.texto(linha.get("client_phone")),
                        "connectionId", linha.get("connection_id")),
                "currentSplitter", Resposta.mapa("code", atual.codigo(), "title", atual.titulo()),
                "condoName", atual.condominio(), "city", atual.cidade(), "site", atual.site(),
                "pendingReason", motivo));
    }
}
