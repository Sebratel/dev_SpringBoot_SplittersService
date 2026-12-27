package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Evento;
import br.com.sebratel.splitters.painel.support.CacheTemporario;
import br.com.sebratel.splitters.painel.support.CacheTemporario.Resultado;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.TituloSplitter.SlotPon;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Cancelamentos por area, por splitter e depois de massivas. */
@Slf4j
@Service
@RequiredArgsConstructor
public class CancelamentosService {

    private static final int DIAS_PADRAO = 365;
    private static final int JANELA_PADRAO = 30;
    private static final int MAX_AREAS = 100;
    private static final int MAX_LINHA_DO_TEMPO = 50;
    private static final int MAX_RANKING = 50;
    private static final Duration JANELA_TENDENCIA = Duration.ofDays(30);

    private final ConsultaPostgres erp;
    private final HistoricoLeituraRepository historico;
    private final CacheTemporario<LocalDate, Map<String, Object>> resumos =
            new CacheTemporario<>(Duration.ofMinutes(30));
    private final CacheTemporario<Consulta, Map<String, Object>> porSplitter =
            new CacheTemporario<>(Duration.ofMinutes(10));
    private final CacheTemporario<String, Map<String, Object>> base = new CacheTemporario<>(Duration.ofHours(1));
    private final CacheTemporario<Consulta, Map<String, Object>> impactos =
            new CacheTemporario<>(Duration.ofMinutes(30));

    private record Consulta(String splitter, LocalDate inicio, Instant evento, int dias) {
    }

    public Map<String, Object> resumo(String inicioInformado, boolean forcar) {
        LocalDate inicio = inicio(inicioInformado);
        return comJanela(inicio, resumos.obter(inicio, forcar, () -> resumir(consultar(inicio), Instant.now())));
    }

    public Map<String, Object> doSplitter(Map<String, String> query, boolean forcar) {
        String titulo = Valores.texto(query.get("title"));
        if (titulo.isEmpty()) {
            throw PainelException.parametro("Parâmetro \"title\" obrigatório.");
        }
        Consulta c = new Consulta(titulo, inicio(query.get("start")), Valores.lerData(query.get("eventAt")),
                Valores.inteiroPositivo(query.get("windowDays"), JANELA_PADRAO));
        return comJanela(c.inicio(), porSplitter.obter(c, forcar, () -> resumirSplitter(
                Cancelamento.ler(erp.listarComRetentativa(SqlPainel.ler("cancelamentos-splitter"), c.inicio(),
                        titulo)), c.evento(), c.dias())));
    }

    public Map<String, Object> aposMassivas(Map<String, String> query, boolean forcar) {
        Consulta c = new Consulta("", inicio(query.get("start")), null,
                Valores.inteiroPositivo(query.get("windowDays"), JANELA_PADRAO));
        return comJanela(c.inicio(), impactos.obter(c, forcar, () -> impacto(c.inicio(), c.dias())));
    }

    /** Clientes ativos por tipo de local: o denominador da taxa de cancelamento. */
    public Resultado<Map<String, Object>> baseAtiva(boolean forcar) {
        return base.obter("", forcar, () -> {
            long condominios = 0;
            long unidades = 0;
            Map<String, Long> porCondominio = new LinkedHashMap<>();
            for (Map<String, Object> l : erp.listarComRetentativa(SqlPainel.ler("cancelamentos-base-ativa"))) {
                long ativos = Valores.inteiro(l.get("active_clients"));
                if (TituloSplitter.CONDOMINIO.equalsIgnoreCase(Valores.texto(l.get("tipo_local")))) {
                    condominios += ativos;
                    String nome = Valores.texto(l.get("nome_condominio"));
                    if (!nome.isEmpty()) {
                        porCondominio.merge(nome, ativos, Long::sum);
                    }
                } else {
                    unidades += ativos;
                }
            }
            return Resposta.mapa("total", condominios + unidades, "byTipoLocal", Resposta.mapa(
                    TituloSplitter.CONDOMINIO, condominios, TituloSplitter.UNIDADE, unidades),
                    "byCondominio", porCondominio);
        });
    }

    private static LocalDate inicio(String informado) {
        if (Valores.texto(informado).isEmpty()) {
            return LocalDate.now(ZoneOffset.UTC).minusDays(DIAS_PADRAO);
        }
        Instant lido = Valores.lerData(informado);
        if (lido == null) {
            throw PainelException.parametro("Parâmetro \"start\" inválido.");
        }
        return LocalDate.ofInstant(lido, ZoneOffset.UTC);
    }

    private static Map<String, Object> comJanela(LocalDate inicio, Resultado<Map<String, Object>> resultado) {
        return Resposta.mapa("success", true, "cached", resultado.emCache(),
                "window", Map.of("start", inicio.toString()), "data", resultado.valor());
    }

    private List<Cancelamento> consultar(LocalDate inicio) {
        return Cancelamento.ler(erp.listarComRetentativa(SqlPainel.ler("cancelamentos"), inicio));
    }

    static Map<String, Object> resumir(List<Cancelamento> todos, Instant agora) {
        List<Cancelamento> cancelamentos = Cancelamento.ultimoPorContrato(todos);
        ContagemPorArea porAp = new ContagemPorArea();
        ContagemPorArea porTitulo = new ContagemPorArea();
        ContagemPorArea porCidade = new ContagemPorArea();
        ContagemPorArea porMes = new ContagemPorArea();
        ContagemPorArea porTipo = new ContagemPorArea();
        ContagemPorArea porCondominio = new ContagemPorArea();
        Map<String, Object> submotivos = Resposta.mapa("insatisfacao", 0L, "concorrencia", 0L, "outros", 0L);
        long recentes = 0;
        long anteriores = 0;
        for (Cancelamento c : cancelamentos) {
            CategoriaCancelamento categoria = c.categoria();
            String tipo = TituloSplitter.tipoLocal(c.splitter());
            String condominio = TituloSplitter.nomeCondominio(c.splitter());
            porAp.somar(ou(c.pontoDeAcesso(), "(sem AP)"), categoria, Map.of());
            porCidade.somar(ou(c.cidade(), "(sem cidade)"), categoria, Map.of());
            porMes.somar(c.mes(), categoria, Map.of());
            porTipo.somar(c.splitter().isEmpty() ? "SEM_CLASSIFICACAO" : tipo, categoria, Map.of());
            if (!c.splitter().isEmpty()) {
                SlotPon slotPon = TituloSplitter.slotPon(c.splitter());
                porTitulo.somar(c.splitter(), categoria, Resposta.mapa("slot", slotPon.slot(), "pon", slotPon.pon(),
                        "accessPoint", ou(c.pontoDeAcesso(), null), "tipoLocal", tipo,
                        "nomeCondominio", condominio));
            }
            if (condominio != null) {
                porCondominio.somar(condominio, categoria, Map.of("tipoLocal", TituloSplitter.CONDOMINIO));
            }
            if (categoria == CategoriaCancelamento.REDE) {
                submotivos.merge(CategoriaCancelamento.submotivo(c.motivo()), 1L, (a, b) -> (Long) a + (Long) b);
                long janelas = Math.floorDiv(Duration.between(c.em(), agora).toMillis(), JANELA_TENDENCIA.toMillis());
                recentes += janelas == 0 ? 1 : 0;
                anteriores += janelas == 1 ? 1 : 0;
            }
        }
        List<Map<String, Object>> splitters = porTitulo.porRede();
        return Resposta.mapa(
                "total", cancelamentos.size(),
                "totalsByCategory", porCategoria(cancelamentos),
                "byAccessPoint", primeiros(porAp.porRede()),
                "bySplitter", primeiros(splitters),
                "churnBySplitterFull", splitters.stream().map(CancelamentosService::semDetalhe).toList(),
                "byCity", primeiros(porCidade.porRede()),
                "monthly", porMes.porChave(),
                "byTipoLocal", porTipo.porTotal(),
                "byCondominio", primeiros(porCondominio.porRede()),
                "redeSubmotives", submotivos,
                "concentration", porAp.concentracao(),
                "trend", Resposta.mapa("windowDays", JANELA_TENDENCIA.toDays(), "redeRecent", recentes,
                        "redePrevious", anteriores, "deltaPct", variacao(recentes, anteriores)));
    }

    private static List<Map<String, Object>> primeiros(List<Map<String, Object>> areas) {
        return areas.stream().limit(MAX_AREAS).toList();
    }

    private static Map<String, Object> semDetalhe(Map<String, Object> splitter) {
        Map<String, Object> enxuto = new LinkedHashMap<>(splitter);
        enxuto.keySet().removeAll(List.of("slot", "pon", "accessPoint", "tipoLocal", "nomeCondominio"));
        return enxuto;
    }

    private static String ou(String texto, String padrao) {
        return texto.isEmpty() ? padrao : texto;
    }

    private static long variacao(long recentes, long anteriores) {
        if (anteriores <= 0) {
            return recentes > 0 ? 100 : 0;
        }
        return Math.round(100.0 * (recentes - anteriores) / anteriores);
    }

    private static Map<String, Object> porCategoria(List<Cancelamento> cancelamentos) {
        Map<String, Object> contagem = CategoriaCancelamento.zeradas();
        cancelamentos.forEach(c -> contagem.merge(c.categoria().chave(), 1L, (a, b) -> (Long) a + (Long) b));
        return contagem;
    }

    static Map<String, Object> resumirSplitter(List<Cancelamento> todos, Instant evento, int dias) {
        List<Cancelamento> cancelamentos = Cancelamento.ultimoPorContrato(todos);
        ContagemPorArea porMes = new ContagemPorArea();
        cancelamentos.forEach(c -> porMes.somar(c.mes(), c.categoria(), Map.of()));
        Map<String, Object> aposEvento = null;
        if (evento != null) {
            List<Cancelamento> naJanela = cancelamentos.stream().filter(c -> naJanela(c.em(), evento, dias)).toList();
            aposEvento = Resposta.mapa("at", Valores.iso(evento), "windowDays", dias,
                    "redeCount", deRede(naJanela), "totalCount", naJanela.size());
        }
        return Resposta.mapa("total", cancelamentos.size(), "totalsByCategory", porCategoria(cancelamentos),
                "monthly", porMes.porChave(),
                "timeline", cancelamentos.stream().sorted(Comparator.comparing(Cancelamento::em).reversed())
                        .limit(MAX_LINHA_DO_TEMPO)
                        .map(c -> Resposta.mapa("canceledAt", Valores.iso(c.em()), "category",
                                c.categoria().chave(), "city", ou(c.cidade(), null))).toList(),
                "postEvent", aposEvento);
    }

    private static boolean naJanela(Instant em, Instant evento, int dias) {
        return !em.isBefore(evento) && !em.isAfter(evento.plus(Duration.ofDays(dias)));
    }

    private static long deRede(List<Cancelamento> cancelamentos) {
        return cancelamentos.stream().filter(c -> c.categoria() == CategoriaCancelamento.REDE).count();
    }

    /** Sem o MariaDB, responde vazio com {@code massivaAvailable: false} em vez de derrubar a tela. */
    private Map<String, Object> impacto(LocalDate inicio, int dias) {
        List<Cancelamento> cancelamentos = consultar(inicio);
        List<Evento> eventos = List.of();
        boolean disponivel = true;
        try {
            eventos = historico.eventosPorSplitter(inicio.atStartOfDay(ZoneOffset.UTC).toInstant());
        } catch (DataAccessException e) {
            log.error("Cancelamentos apos massiva sem o historico de massivas", e);
            disponivel = false;
        }
        return Resposta.mapa("windowDays", dias, "eventsCount", eventos.size(), "massivaAvailable", disponivel,
                "ranking", ranking(cancelamentos, eventos, dias));
    }

    /** Cada cancelamento conta uma vez por splitter, mesmo que caia na janela de varias massivas. */
    static List<Map<String, Object>> ranking(List<Cancelamento> cancelamentos, List<Evento> eventos, int dias) {
        Map<String, List<Evento>> eventosPorTitulo = new HashMap<>();
        for (Evento evento : eventos) {
            if (!evento.splitterTitle().isEmpty()) {
                eventosPorTitulo.computeIfAbsent(chave(evento.splitterTitle()), t -> new ArrayList<>()).add(evento);
            }
        }
        Map<String, List<Cancelamento>> aposEvento = new LinkedHashMap<>();
        for (Cancelamento c : cancelamentos) {
            boolean naJanela = eventosPorTitulo.getOrDefault(chave(c.splitter()), List.of()).stream()
                    .anyMatch(evento -> naJanela(c.em(), evento.openedAt(), dias));
            if (naJanela) {
                aposEvento.computeIfAbsent(chave(c.splitter()), t -> new ArrayList<>()).add(c);
            }
        }
        List<Map<String, Object>> ranking = new ArrayList<>();
        aposEvento.forEach((titulo, perdidos) -> {
            List<Evento> doSplitter = eventosPorTitulo.get(titulo);
            Evento ultimo = doSplitter.stream().max(Comparator.comparing(Evento::openedAt)).orElseThrow();
            ranking.add(Resposta.mapa("splitterTitle", ultimo.splitterTitle(),
                    "tipoLocal", TituloSplitter.tipoLocal(ultimo.splitterTitle()),
                    "nomeCondominio", TituloSplitter.nomeCondominio(ultimo.splitterTitle()),
                    "eventAt", Valores.iso(ultimo.openedAt()), "eventsCount", doSplitter.size(),
                    "redeCount", deRede(perdidos), "totalCount", (long) perdidos.size()));
        });
        return ranking.stream().sorted(Comparator.comparingLong((Map<String, Object> r) -> (Long) r.get("redeCount"))
                .thenComparingLong(r -> (Long) r.get("totalCount")).reversed()).limit(MAX_RANKING).toList();
    }

    private static String chave(String titulo) {
        return titulo.toLowerCase(Locale.ROOT);
    }
}
