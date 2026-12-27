package br.com.sebratel.splitters.painel.db;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SQL de {@code resources/sql/painel}. {@code {{nome}}} inclui outro arquivo; {@code {{:nome}}} e um trecho montado
 * pelo codigo a cada chamada, nunca com texto vindo da requisicao (valores vao sempre em {@code $n}).
 */
public final class SqlPainel {

    private static final Pattern INCLUSAO = Pattern.compile("\\{\\{([a-z-]+)}}");
    private static final Map<String, String> CARREGADOS = new ConcurrentHashMap<>();

    private SqlPainel() {
    }

    public static String ler(String nome) {
        String pronto = CARREGADOS.get(nome);
        if (pronto == null) {
            pronto = montar(nome);
            CARREGADOS.put(nome, pronto);
        }
        return pronto;
    }

    public static String ler(String nome, Map<String, String> trechos) {
        String sql = ler(nome);
        for (Map.Entry<String, String> trecho : trechos.entrySet()) {
            sql = sql.replace("{{:" + trecho.getKey() + "}}", trecho.getValue());
        }
        return sql;
    }

    private static String montar(String nome) {
        String texto;
        try {
            texto = new ClassPathResource("sql/painel/" + nome + ".sql").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("SQL do painel ausente: " + nome, e);
        }
        Matcher matcher = INCLUSAO.matcher(texto);
        StringBuilder sql = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sql, Matcher.quoteReplacement(ler(matcher.group(1))));
        }
        return matcher.appendTail(sql).toString();
    }
}
