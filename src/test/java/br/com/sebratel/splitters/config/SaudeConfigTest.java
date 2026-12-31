package br.com.sebratel.splitters.config;

import br.com.sebratel.splitters.massiva.config.MassivaDbConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.health.HealthContributorAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.health.HealthEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.jdbc.DataSourceHealthContributorAutoConfiguration;
import org.springframework.boot.actuate.health.CompositeHealth;
import org.springframework.boot.actuate.health.HealthComponent;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** MariaDB das massivas sempre inalcancavel (porta 1): o health depende so do ERP. */
class SaudeConfigTest {

    private static final String FORA = "jdbc:mariadb://127.0.0.1:1/DB_Massives?connectTimeout=200";

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(HealthContributorAutoConfiguration.class,
                    HealthEndpointAutoConfiguration.class, DataSourceHealthContributorAutoConfiguration.class))
            .withUserConfiguration(MassivaDbConfig.class)
            .withPropertyValues("spring.datasource.massiva.url=" + FORA,
                    "spring.datasource.massiva.driver-class-name=org.mariadb.jdbc.Driver");

    private static HikariDataSource erp(String url) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setInitializationFailTimeout(-1);
        dataSource.setConnectionTimeout(5000);
        return dataSource;
    }

    private void saude(String urlErp, Status esperado) {
        contexto.withUserConfiguration(SaudeConfig.class)
                .withBean("erpDataSource", DataSource.class, () -> erp(urlErp), b -> b.setPrimary(true))
                .run(context -> {
                    HealthComponent saude = context.getBean(HealthEndpoint.class).health();
                    assertThat(saude.getStatus()).isEqualTo(esperado);
                    assertThat(((CompositeHealth) saude).getComponents()).containsKey("db");
                });
    }

    @Test
    @DisplayName("MariaDB das massivas fora do ar nao derruba o health do servico")
    void massivaFora() {
        saude("jdbc:h2:mem:saude", Status.UP);
    }

    @Test
    @DisplayName("ERP fora do ar continua derrubando o health")
    void erpFora() {
        saude(FORA, Status.DOWN);
    }
}
