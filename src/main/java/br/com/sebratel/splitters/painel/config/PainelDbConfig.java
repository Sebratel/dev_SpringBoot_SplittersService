package br.com.sebratel.splitters.painel.config;

import br.com.sebratel.splitters.painel.db.BancoOnu;
import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
@EnableConfigurationProperties(PainelProperties.class)
public class PainelDbConfig {

    private static final long TIMEOUT_CONEXAO_MS = 5_000L;

    @Bean
    public ConsultaPostgres consultaErp(@Qualifier("erpDataSource") DataSource erpDataSource) {
        return new ConsultaPostgres(erpDataSource);
    }

    /** O pool fica dentro do BancoOnu: se fosse um bean DataSource, disputaria a injecao com o do ERP. */
    @Bean
    public BancoOnu bancoOnu(PainelProperties properties) {
        PainelProperties.Onu onu = properties.onu();
        if (!PainelProperties.preenchido(onu.url())) {
            return new BancoOnu(null);
        }
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setPoolName("onu-postgres");
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setJdbcUrl(onu.url());
        dataSource.setUsername(onu.user());
        dataSource.setPassword(onu.pass());
        dataSource.setMaximumPoolSize(onu.poolMax());
        dataSource.setMinimumIdle(1);
        dataSource.setReadOnly(true);
        dataSource.setInitializationFailTimeout(-1);
        dataSource.setConnectionTimeout(TIMEOUT_CONEXAO_MS);
        return new BancoOnu(dataSource);
    }
}
