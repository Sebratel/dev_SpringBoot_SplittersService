package br.com.sebratel.splitters.painel.db;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executa os SQL de {@code resources/sql/painel} com os mesmos {@code $1, $2...} do servidor Node. Os parametros vao
 * como texto sem tipo (o PostgreSQL infere pelo contexto), igual ao driver do Node: com {@code setString} do JDBC
 * comparacoes como {@code timestamp >= $1} seriam recusadas.
 */
public class ConsultaPostgres {

    private static final Pattern PARAMETRO = Pattern.compile("\\$(\\d+)");
    private static final long ESPERA_RETENTATIVA_MS = 180L;

    private final JdbcTemplate jdbc;
    private final LinhaPostgres linha = new LinhaPostgres();

    public ConsultaPostgres(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    public List<Map<String, Object>> listar(String sql, Object... parametros) {
        List<Integer> ordem = new ArrayList<>();
        Matcher matcher = PARAMETRO.matcher(sql);
        StringBuilder jdbcSql = new StringBuilder();
        while (matcher.find()) {
            ordem.add(Integer.parseInt(matcher.group(1)));
            matcher.appendReplacement(jdbcSql, "?");
        }
        matcher.appendTail(jdbcSql);
        String texto = jdbcSql.toString();
        return jdbc.query(connection -> preparar(connection, texto, ordem, parametros), linha);
    }

    /** Uma nova tentativa quando a conexao cai no meio (reinicio ou failover do banco). So para leitura. */
    public List<Map<String, Object>> listarComRetentativa(String sql, Object... parametros) {
        try {
            return listar(sql, parametros);
        } catch (DataAccessResourceFailureException | TransientDataAccessException e) {
            esperar(e);
            return listar(sql, parametros);
        }
    }

    private static void esperar(RuntimeException causa) {
        try {
            Thread.sleep(ESPERA_RETENTATIVA_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw causa;
        }
    }

    private static PreparedStatement preparar(Connection connection, String sql, List<Integer> ordem,
                                              Object... parametros) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        for (int i = 0; i < ordem.size(); i++) {
            statement.setObject(i + 1, textoDe(parametros[ordem.get(i) - 1]), Types.OTHER);
        }
        return statement;
    }

    static String textoDe(Object valor) {
        if (valor == null) {
            return null;
        }
        if (valor instanceof Collection<?> itens) {
            StringBuilder literal = new StringBuilder("{");
            for (Object item : itens) {
                if (literal.length() > 1) {
                    literal.append(',');
                }
                if (item == null) {
                    literal.append("NULL");
                } else {
                    literal.append('"')
                            .append(item.toString().replace("\\", "\\\\").replace("\"", "\\\""))
                            .append('"');
                }
            }
            return literal.append('}').toString();
        }
        return valor.toString();
    }
}
