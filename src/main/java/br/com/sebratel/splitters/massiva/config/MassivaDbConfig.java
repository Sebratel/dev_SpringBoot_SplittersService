package br.com.sebratel.splitters.massiva.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/** MariaDB do Splitters (DB_Massives). O ERP continua sendo o datasource principal do servico. */
@Configuration
@EnableConfigurationProperties(MassivaProperties.class)
public class MassivaDbConfig {

    private static final long TIMEOUT_CONEXAO_MS = 5_000L;

    @Bean
    @ConfigurationProperties("spring.datasource.massiva")
    public DataSourceProperties massivaDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    public DataSource massivaDataSource(
            @Qualifier("massivaDataSourceProperties") DataSourceProperties massivaDataSourceProperties) {
        HikariDataSource dataSource = massivaDataSourceProperties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
        dataSource.setPoolName("massiva-mariadb");
        // MariaDB fora do ar nao derruba as demais rotas deste servico na subida...
        dataSource.setInitializationFailTimeout(-1);
        // ...e e percebido rapido, antes de qualquer chamada a Voalle.
        dataSource.setConnectionTimeout(TIMEOUT_CONEXAO_MS);
        return dataSource;
    }

    @Bean
    public JdbcTemplate massivaJdbcTemplate(@Qualifier("massivaDataSource") DataSource massivaDataSource) {
        return new JdbcTemplate(massivaDataSource);
    }

    @Bean
    public TransactionTemplate massivaTransaction(@Qualifier("massivaDataSource") DataSource massivaDataSource) {
        return new TransactionTemplate(new DataSourceTransactionManager(massivaDataSource));
    }
}
