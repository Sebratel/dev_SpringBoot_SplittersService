package br.com.sebratel.splitters.painel.db;

import br.com.sebratel.splitters.painel.support.Valores;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Linha com os nomes de coluna do SQL e os mesmos tipos que as telas recebiam do servidor Node: {@code bigint} e
 * {@code numeric} como texto, datas como instante ISO em UTC (as sem fuso sao horario de Brasilia).
 */
class LinhaPostgres implements RowMapper<Map<String, Object>> {

    @Override
    public Map<String, Object> mapRow(ResultSet rs, int rowNum) throws SQLException {
        ResultSetMetaData colunas = rs.getMetaData();
        Map<String, Object> linha = new LinkedHashMap<>();
        for (int i = 1; i <= colunas.getColumnCount(); i++) {
            linha.put(colunas.getColumnLabel(i), valor(rs, i, colunas.getColumnTypeName(i)));
        }
        return linha;
    }

    private static Object valor(ResultSet rs, int i, String tipo) throws SQLException {
        String texto = rs.getString(i);
        if (texto == null) {
            return null;
        }
        return switch (tipo) {
            case "int2", "int4", "serial" -> Integer.valueOf(texto);
            case "float4", "float8" -> finito(Double.valueOf(texto));
            case "bool" -> rs.getBoolean(i);
            case "timestamp" -> Valores.iso(Valores.instante(rs.getObject(i, LocalDateTime.class)));
            case "timestamptz" -> Valores.iso(rs.getObject(i, OffsetDateTime.class).toInstant());
            case "date" -> Valores.iso(Valores.instante(rs.getObject(i, LocalDate.class).atStartOfDay()));
            case "_text", "_varchar" -> lista(rs.getArray(i));
            default -> texto;
        };
    }

    private static Double finito(Double valor) {
        return Double.isFinite(valor) ? valor : null;
    }

    private static List<Object> lista(Array array) throws SQLException {
        return Arrays.asList((Object[]) array.getArray());
    }
}
