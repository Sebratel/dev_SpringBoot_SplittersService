package br.com.sebratel.splitters.painel.catalogo;

import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.Valores;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Traduz os filtros da lista de splitters em SQL. Os valores vao sempre como parametro, nunca no texto. */
public final class FiltroSplitters {

    private static final String CODIGO = "base.\"CÓDIGO[SPLT.SECUNDARIO]\"";
    private static final Set<String> SITUACOES = Set.of("normal", "alerta", "critico", "excedente");
    private static final String SITUACAO_SQL = """
            WHERE (
              CASE
                WHEN detailed."CAPACIDADE[SPLT.SECUNDARIO]" IS NULL
                  OR detailed."CAPACIDADE[SPLT.SECUNDARIO]" <= 0 THEN 'normal'
                WHEN detailed."BUSY_COUNT" > detailed."CAPACIDADE[SPLT.SECUNDARIO]" THEN 'excedente'
                WHEN detailed."BUSY_COUNT" = detailed."CAPACIDADE[SPLT.SECUNDARIO]" THEN 'critico'
                WHEN (detailed."BUSY_COUNT"::double precision
                  / NULLIF(detailed."CAPACIDADE[SPLT.SECUNDARIO]", 0)) > 0.7 THEN 'alerta'
                ELSE 'normal'
              END
            ) = ANY(""";

    private final List<String> clausulas = new ArrayList<>();
    private final List<Object> valores = new ArrayList<>();
    private final String situacao;

    public FiltroSplitters(Map<String, String> query) {
        busca(query.get("search"));
        igualAUm("COALESCE(NULLIF(TRIM(base.\"PONTO DE ACESSO CODE\"), ''), TRIM(base.\"PONTO DE ACESSO\"))",
                Valores.csv(query.get("olts")));
        igualAUm("TRIM(base.\"SPLT.PRIMARIO\")", Valores.csv(query.get("primarySplitters")));
        ruas(Valores.csv(query.get("streets")));
        igualAUm("TRIM(base.\"CIDADE[SITE]\")", Valores.csv(query.get("cities")));
        igualAUm("TRIM(base.\"NOME CONDOMÍNIO\")", Valores.csv(query.get("condominiums")));
        igualAUm("UPPER((regexp_match(base.\"SPLT.SECUNDARIO\", '\\yBL(?:OCO)?\\s+([A-Z0-9]+)', 'i'))[1])",
                Valores.csv(query.get("blocks")).stream().map(b -> b.toUpperCase(Locale.ROOT)).toList());
        tipoLocal(query.get("localKind"));
        slotEPon(Valores.lerInteiro(query.get("oltSlot")), Valores.lerInteiro(query.get("oltPort")));
        listaDeCodigos(query.get("withOpenMassiva"), Valores.csv(query.get("openMassivaSplitterCodes")));
        listaDeCodigos(query.get("withMaintenance"), Valores.csv(query.get("maintenanceSplitterCodes")));
        if ("1".equals(Valores.texto(query.get("signalLevelActive")))) {
            listaDeCodigos("1", Valores.csv(query.get("signalLevelSplitterCodes")));
        }
        corporativos(Valores.texto(query.get("corporateClients")).toLowerCase(Locale.ROOT));
        List<String> situacoes = Valores.csv(query.get("statuses")).stream()
                .map(s -> s.toLowerCase(Locale.ROOT)).filter(SITUACOES::contains).toList();
        this.situacao = situacoes.isEmpty() ? "" : SITUACAO_SQL + parametro(situacoes) + ")";
    }

    public String where() {
        return clausulas.isEmpty() ? "" : "WHERE " + String.join(" AND ", clausulas);
    }

    public String situacao() {
        return situacao;
    }

    public Object[] valores() {
        return valores.toArray();
    }

    /** Valores do filtro seguidos de limite e deslocamento. */
    public Object[] valoresCom(int limite, long deslocamento) {
        List<Object> todos = new ArrayList<>(valores);
        todos.add(limite);
        todos.add(deslocamento);
        return todos.toArray();
    }

    public String pagina() {
        return "LIMIT $" + (valores.size() + 1) + " OFFSET $" + (valores.size() + 2);
    }

    private String parametro(Object valor) {
        valores.add(valor);
        return "$" + valores.size();
    }

    private void busca(String texto) {
        if (texto == null || texto.isEmpty()) {
            return;
        }
        String p = parametro("%" + texto + "%");
        List<String> colunas = List.of("SPLT.SECUNDARIO", TituloSplitter.CODIGO, "NOME CLIENTE", "USUÁRIO[CLIENTE]",
                "CODIGO_INTEGRACAO");
        clausulas.add("(" + String.join(" OR ",
                colunas.stream().map(c -> "base.\"" + c + "\" ILIKE " + p).toList()) + ")");
    }

    private void igualAUm(String expressao, List<String> itens) {
        if (!itens.isEmpty()) {
            clausulas.add(expressao + " = ANY(" + parametro(itens) + ")");
        }
    }

    private void ruas(List<String> ruas) {
        if (!ruas.isEmpty()) {
            clausulas.add("(" + String.join(" OR ", ruas.stream()
                    .map(rua -> "base.\"RUA[SPLT.SECUNDARIO]\" ILIKE " + parametro("%" + rua + "%")).toList()) + ")");
        }
    }

    private void tipoLocal(String informado) {
        String tipo = Valores.semAcento(Valores.texto(informado).toUpperCase(Locale.ROOT));
        if ("CONDOMINIO".equals(tipo)) {
            clausulas.add("TRIM(base.\"TIPO LOCAL\") = " + parametro(TituloSplitter.CONDOMINIO));
        } else if (TituloSplitter.UNIDADE.equals(tipo)) {
            clausulas.add("TRIM(base.\"TIPO LOCAL\") = " + parametro(TituloSplitter.UNIDADE));
        }
    }

    private void slotEPon(Integer slot, Integer pon) {
        if (slot != null) {
            clausulas.add(numeroDoTitulo(" - 1", "COALESCE(base.\"SLOT[SPLT.SECUNDARIO]\"::int, 0)")
                    + " = " + parametro(slot));
        }
        if (pon != null) {
            clausulas.add(numeroDoTitulo("", "COALESCE(base.\"PORTA EXTRAÍDA[SPLT.SECUNDARIO]\"::int,"
                    + " base.\"PORTA[SPLT.PRIMARIO]\"::int, 0)") + " = " + parametro(pon));
        }
    }

    /** Mesma regra de {@link TituloSplitter#slotPon(Object, Object)}, em SQL. */
    private static String numeroDoTitulo(String posicao, String alternativa) {
        String titulo = numerosAntesDaBarra("\"SPLT.SECUNDARIO\"");
        String codigo = numerosAntesDaBarra("\"CÓDIGO[SPLT.SECUNDARIO]\"");
        return "(CASE WHEN COALESCE(cardinality(" + titulo + "), 0) >= 2 THEN (" + titulo
                + "[cardinality(" + titulo + ")" + posicao + "])::int WHEN COALESCE(cardinality(" + codigo
                + "), 0) >= 2 THEN (" + codigo + "[cardinality(" + codigo + ")" + posicao + "])::int ELSE "
                + alternativa + " END)";
    }

    private static String numerosAntesDaBarra(String coluna) {
        return "(SELECT array_agg(m[1] ORDER BY ord) FROM regexp_matches(split_part(trim(COALESCE(base." + coluna
                + ", '')::text), '/', 1), '[0-9]+', 'g') WITH ORDINALITY AS dt(m, ord))";
    }

    /** "1": so os codigos da lista (lista vazia = nada). "0": todos menos eles. Outro valor: sem filtro. */
    private void listaDeCodigos(String opcao, List<String> codigos) {
        String escolha = Valores.texto(opcao);
        if ("1".equals(escolha)) {
            clausulas.add(codigos.isEmpty() ? "1 = 0" : CODIGO + " = ANY(" + parametro(codigos) + ")");
        } else if ("0".equals(escolha) && !codigos.isEmpty()) {
            clausulas.add(CODIGO + " <> ALL(" + parametro(codigos) + ")");
        }
    }

    private void corporativos(String opcao) {
        if (opcao.equals("with") || opcao.equals("with-corporate")) {
            clausulas.add("base.\"CORPORATIVO\" IS TRUE");
        } else if (opcao.equals("without") || opcao.equals("without-corporate")) {
            clausulas.add("NOT EXISTS (SELECT 1 FROM (" + SqlPainel.ler("base") + ") corp_base"
                    + " WHERE corp_base.\"ID[SPLT.SECUNDARIO]\" = base.\"ID[SPLT.SECUNDARIO]\""
                    + " AND corp_base.\"CORPORATIVO\" IS TRUE)");
        }
    }
}
