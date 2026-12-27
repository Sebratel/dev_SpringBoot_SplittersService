package br.com.sebratel.splitters.painel.catalogo;

import br.com.sebratel.splitters.painel.config.PainelProperties;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.massiva.EstatisticaMassiva;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/** Catalogo de splitters, OLTs e rotas, lido do ERP. */
@Service
@RequiredArgsConstructor
public class CatalogoService {

    private static final int TOPO_PRIORIDADE = 5;
    private static final int LOTE_CODIGOS = 800;
    private static final int LIMITE_PADRAO = 5_000;
    private static final int LIMITE_MAXIMO = 20_000;
    private static final int PAGINA_MAXIMA = 5_000;
    private static final int DIAS_MANUTENCAO = 29;
    private static final String SEM_MAPEAMENTO = "SEM_MAPEAMENTO";
    private static final List<String> CATALOGOS_PADRAO =
            List.of("Oper. Reparo", "Oper. Tecnologia", "Equipe reparo", "Equipe tecnologia");

    private final ConsultaPostgres erp;
    private final HistoricoLeituraRepository historico;
    private final PainelProperties properties;

    /** Consultas sem filtro, uma por arquivo SQL. */
    public List<Map<String, Object>> listar(String sql) {
        return erp.listar(SqlPainel.ler(sql));
    }

    public Map<String, Object> paginar(Map<String, String> query) {
        int pagina = Valores.inteiroPositivo(query.get("page"), 1);
        int limite = Math.min(PAGINA_MAXIMA, Valores.inteiroPositivo(query.get("limit"), 20));
        FiltroSplitters filtro = new FiltroSplitters(query);
        long total = Valores.inteiro(erp.listar(sql("splitters-contagem", filtro), filtro.valores())
                .getFirst().get("total"));
        List<Map<String, Object>> linhas = erp.listar(sql("splitters-pagina", filtro),
                filtro.valoresCom(limite, (long) (pagina - 1) * limite));
        return Resposta.mapa("success", true, "count", linhas.size(), "totalCount", total, "page", pagina,
                "limit", limite, "data", linhas);
    }

    private static String sql(String nome, FiltroSplitters filtro) {
        return SqlPainel.ler(nome, Map.of("filtro", filtro.where(), "situacao", filtro.situacao(),
                "pagina", filtro.pagina()));
    }

    /** Os 5 splitters de maior nota entre os que passam no filtro. */
    public Map<String, Object> prioridadeOperacional(Map<String, String> query) {
        FiltroSplitters filtro = new FiltroSplitters(query);
        List<Map<String, Object>> linhas = erp.listar(SqlPainel.ler("splitters-pagina",
                Map.of("filtro", filtro.where(), "situacao", filtro.situacao(), "pagina", "")), filtro.valores());
        List<String> codigos = linhas.stream().map(CatalogoService::codigo).filter(c -> !c.isEmpty())
                .distinct().toList();
        Map<String, EstatisticaMassiva> massivas = new HashMap<>();
        for (int i = 0; i < codigos.size(); i += LOTE_CODIGOS) {
            massivas.putAll(historico.estatisticas(
                    codigos.subList(i, Math.min(i + LOTE_CODIGOS, codigos.size())), null, null));
        }
        List<Map<String, Object>> topo = linhas.stream()
                .map(linha -> Candidato.de(linha, massivas.getOrDefault(codigo(linha), EstatisticaMassiva.VAZIA)))
                .sorted(Candidato.MAIS_CRITICO_PRIMEIRO)
                .limit(TOPO_PRIORIDADE)
                .map(Candidato::resposta)
                .toList();
        return Resposta.mapa("success", true, "totalCount", linhas.size(), "scannedCount", linhas.size(),
                "truncated", false, "massivaSource", "mysql-history", "data", topo);
    }

    private static String codigo(Map<String, Object> linha) {
        return Valores.texto(linha.get(TituloSplitter.CODIGO));
    }

    private record Candidato(String codigo, String titulo, long ocupadas, long capacidade, EstatisticaMassiva massivas,
                             PontuacaoOperacional nota) {

        private static final Comparator<Candidato> MAIS_CRITICO_PRIMEIRO = Comparator
                .comparingLong((Candidato c) -> c.nota.score()).reversed()
                .thenComparing(Comparator.comparingLong((Candidato c) -> c.massivas.openTickets()).reversed())
                .thenComparing(Comparator.comparingLong(
                        (Candidato c) -> c.massivas.affectedClientsTotal()).reversed())
                .thenComparing(Comparator.comparingDouble(Candidato::ocupacao).reversed())
                .thenComparing(Candidato::codigo, Valores.ordemAlfabetica());

        static Candidato de(Map<String, Object> linha, EstatisticaMassiva massivas) {
            long capacidade = Valores.inteiro(linha.get("CAPACIDADE[SPLT.SECUNDARIO]"));
            long ocupadas = Valores.inteiro(linha.get("BUSY_COUNT"));
            return new Candidato(CatalogoService.codigo(linha),
                    Objects.toString(linha.get(TituloSplitter.TITULO), ""), ocupadas, capacidade, massivas,
                    PontuacaoOperacional.calcular(ocupadas, capacidade, massivas.totalTickets(),
                            massivas.openTickets(), massivas.affectedClientsTotal()));
        }

        double ocupacao() {
            return capacidade > 0 ? (double) ocupadas / capacidade : 0;
        }

        Map<String, Object> resposta() {
            return Resposta.mapa(
                    "splitter", Resposta.mapa("code", codigo, "title", titulo, "busyCount", ocupadas,
                            "outPorts", capacidade),
                    "massivaStats", massivas, "operationalScore", nota);
        }
    }

    public Map<String, Object> opcoesDeFiltro() {
        TreeSet<String> ruas = new TreeSet<>(Valores.ordemAlfabetica());
        TreeSet<String> cidades = new TreeSet<>(Valores.ordemAlfabetica());
        TreeSet<String> condominios = new TreeSet<>(Valores.ordemAlfabetica());
        TreeSet<String> blocos = new TreeSet<>(Valores.ordemAlfabetica());
        for (Map<String, Object> linha : listar("opcoes-filtro")) {
            incluir(ruas, linha.get("street"));
            incluir(cidades, linha.get("city"));
            incluir(condominios, linha.get("condominium"));
            incluir(blocos, linha.get("block"));
        }
        return Resposta.mapa("streets", ruas, "cities", cidades, "condominiums", condominios, "blocks", blocos);
    }

    private static void incluir(TreeSet<String> itens, Object valor) {
        if (valor != null && !valor.toString().isEmpty()) {
            itens.add(valor.toString());
        }
    }

    /** Aceita o codigo ou o titulo do splitter. */
    public Map<String, Object> porCodigo(String codigo) {
        List<Map<String, Object>> linhas =
                erp.listarComRetentativa(SqlPainel.ler("splitter-por-codigo"), exigirCodigo(codigo));
        if (linhas.isEmpty()) {
            throw new PainelException(Codigo.NAO_ENCONTRADO, "Splitter não encontrado.");
        }
        return linhas.getFirst();
    }

    public List<Map<String, Object>> conexoes(String codigo) {
        return erp.listar(SqlPainel.ler("conexoes-splitter"), exigirCodigo(codigo));
    }

    public Map<String, Object> vizinhos(String codigo, String raio) {
        double metros = raioOu200(raio);
        List<Map<String, Object>> linhas = erp.listar(SqlPainel.ler("vizinhos"), exigirCodigo(codigo), metros);
        return Resposta.mapa("success", true, "radiusMeters", metros, "count", linhas.size(), "data", linhas);
    }

    static String exigirCodigo(String codigo) {
        String texto = Valores.texto(codigo);
        if (texto.isEmpty()) {
            throw PainelException.parametro("Parametro code obrigatorio.");
        }
        return texto;
    }

    static double raioOu200(String raio) {
        Double metros = Valores.numeroOuNulo(raio);
        return metros != null && metros > 0 ? metros : 200;
    }

    /** Manutencoes abertas no periodo (padrao: ultimos 30 dias), agrupadas por splitter. */
    public Map<String, Object> manutencoes(Map<String, String> query) {
        LocalDate hoje = LocalDate.now(Valores.BRASILIA);
        Instant inicio = Objects.requireNonNullElseGet(Valores.lerData(query.get("start")),
                () -> Valores.instante(hoje.minusDays(DIAS_MANUTENCAO).atStartOfDay()));
        Instant fim = Objects.requireNonNullElseGet(Valores.lerData(query.get("end")),
                () -> Valores.instante(hoje.atTime(LocalTime.of(23, 59, 59, 999_000_000))));
        if (inicio.isAfter(fim)) {
            throw PainelException.parametro("Parâmetros inválidos: start precisa ser menor ou igual a end.");
        }
        List<String> catalogos = Valores.csv(query.get("catalogs"));
        if (catalogos.isEmpty()) {
            List<String> configurados = properties.catalogosManutencao();
            catalogos = configurados == null || configurados.isEmpty() ? CATALOGOS_PADRAO : configurados;
        }
        List<String> codigos = Valores.csv(query.get("splitterCodes"));
        int limite = Math.min(LIMITE_MAXIMO, Valores.inteiroPositivo(query.get("limit"), LIMITE_PADRAO));
        List<Object> valores = new ArrayList<>(List.of(Valores.iso(inicio), Valores.iso(fim), catalogos));
        if (!codigos.isEmpty()) {
            valores.add(codigos);
        }
        String sql = SqlPainel.ler("manutencoes", Map.of("limite", String.valueOf(limite),
                "filtro", codigos.isEmpty() ? "" : "WHERE splitter_code = ANY($4::text[])"));
        List<Map<String, Object>> linhas = erp.listarComRetentativa(sql, valores.toArray());
        return Resposta.mapa("start", Valores.iso(inicio), "end", Valores.iso(fim), "catalogs", catalogos,
                "rows", linhas, "totals", totais(linhas));
    }

    private static Map<String, Object> totais(List<Map<String, Object>> linhas) {
        List<Map<String, Object>> semSplitter =
                linhas.stream().filter(linha -> SEM_MAPEAMENTO.equals(linha.get("splitterCode"))).toList();
        return Resposta.mapa(
                "totalMaintenances", somar(linhas, "totalMaintenances"),
                "totalProtocols", somar(linhas, "uniqueProtocols"),
                "totalClients", somar(linhas, "uniqueClients"),
                "openMaintenances", somar(linhas, "openMaintenances"),
                "splittersWithMaintenances", linhas.size() - semSplitter.size(),
                "unmappedMaintenances", somar(semSplitter, "totalMaintenances"));
    }

    private static long somar(List<Map<String, Object>> linhas, String coluna) {
        return linhas.stream().mapToLong(linha -> Valores.inteiro(linha.get(coluna))).sum();
    }
}
