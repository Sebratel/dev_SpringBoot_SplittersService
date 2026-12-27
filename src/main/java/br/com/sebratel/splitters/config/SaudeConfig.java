package br.com.sebratel.splitters.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.actuate.autoconfigure.health.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.actuate.health.HealthContributor;
import org.springframework.boot.actuate.jdbc.DataSourceHealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * So o ERP entra no {@code /actuator/health}. O Spring incluiria todo DataSource, e o MariaDB das massivas fora do
 * ar marcaria o servico inteiro como indisponivel, embora so as rotas de massiva dependam dele.
 */
@Configuration
public class SaudeConfig {

    /** O nome do bean substitui a verificacao automatica do Spring e mantem o item "db" na resposta. */
    @Bean
    @ConditionalOnEnabledHealthIndicator("db")
    public HealthContributor dbHealthContributor(@Qualifier("erpDataSource") DataSource erpDataSource) {
        return new DataSourceHealthIndicator(erpDataSource);
    }
}
