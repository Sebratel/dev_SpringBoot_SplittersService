package br.com.sebratel.splitters.painel.db;

import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;
import java.util.Map;

/** Banco de monitoramento de ONU. Opcional: sem URL, {@link #configurado()} e falso. */
public class BancoOnu implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final ConsultaPostgres consulta;

    public BancoOnu(HikariDataSource dataSource) {
        this(dataSource, dataSource == null ? null : new ConsultaPostgres(dataSource));
    }

    BancoOnu(HikariDataSource dataSource, ConsultaPostgres consulta) {
        this.dataSource = dataSource;
        this.consulta = consulta;
    }

    /** Para testes: usa a consulta informada, sem pool proprio. */
    public static BancoOnu com(ConsultaPostgres consulta) {
        return new BancoOnu(null, consulta);
    }

    public boolean configurado() {
        return consulta != null;
    }

    public void exigirConfigurado() {
        if (!configurado()) {
            throw new PainelException(Codigo.NAO_CONFIGURADO, "Banco de monitoramento de ONU não configurado.");
        }
    }

    public List<Map<String, Object>> listar(String sql, Object... parametros) {
        exigirConfigurado();
        try {
            return consulta.listar(sql, parametros);
        } catch (DataAccessResourceFailureException e) {
            throw new PainelException(Codigo.INTEGRACAO_INDISPONIVEL,
                    "Banco de monitoramento ONU inacessível.", e);
        }
    }

    @Override
    public void close() {
        if (dataSource != null) {
            dataSource.close();
        }
    }
}
