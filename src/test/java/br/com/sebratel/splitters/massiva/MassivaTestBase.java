package br.com.sebratel.splitters.massiva;

import br.com.sebratel.splitters.massiva.config.MassivaProperties;
import br.com.sebratel.splitters.massiva.exceptions.VoalleException;
import br.com.sebratel.splitters.massiva.integration.VoalleClient;
import br.com.sebratel.splitters.massiva.repository.MassivaHistoryRepository;
import br.com.sebratel.splitters.massiva.service.AberturaMassivaService;
import br.com.sebratel.splitters.massiva.service.AtualizacaoMassivaService;
import br.com.sebratel.splitters.massiva.service.ChavesDeAbertura;
import br.com.sebratel.splitters.massiva.service.EncerramentoMassivaService;
import br.com.sebratel.splitters.massiva.service.FinalizacaoMassivaService;
import br.com.sebratel.splitters.massiva.service.FinalizacaoVoalleService;
import br.com.sebratel.splitters.repository.erp.splitters.StatusProtocoloRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/** Servicos reais sobre um banco real (H2 em modo MariaDB); so a Voalle e o ERP sao simulados. */
abstract class MassivaTestBase {

    protected static final int ENCERRADO = 4;
    protected static final int CANCELADO = 8;
    protected static final int ABERTO = 1;

    protected final VoalleClient voalle = mock(VoalleClient.class);
    protected final StatusProtocoloRepository erp = mock(StatusProtocoloRepository.class);
    protected JdbcTemplate jdbc;
    protected MassivaHistoryRepository repository;
    protected int commitsQueFalham;

    protected AberturaMassivaService abertura;
    protected EncerramentoMassivaService encerramento;
    protected AtualizacaoMassivaService atualizacao;
    protected FinalizacaoMassivaService finalizacao;
    protected TransactionTemplate transacao;

    @BeforeEach
    void montar() {
        DriverManagerDataSource banco = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MariaDB;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        new ResourceDatabasePopulator(new ClassPathResource("massiva-schema.sql")).execute(banco);
        jdbc = new JdbcTemplate(banco);
        repository = spy(new MassivaHistoryRepository(jdbc));
        transacao = new TransactionTemplate(new DataSourceTransactionManager(banco) {
            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                if (commitsQueFalham > 0) {
                    commitsQueFalham--;
                    super.doRollback(status);
                    throw new TransactionSystemException("conexao perdida no commit");
                }
                super.doCommit(status);
            }
        });
        MassivaProperties properties = new MassivaProperties("http://localhost", null, null, Duration.ofSeconds(1),
                Duration.ofSeconds(1), ENCERRADO, CANCELADO, 2, Duration.ofMillis(1));
        FinalizacaoVoalleService naVoalle = new FinalizacaoVoalleService(voalle, erp, properties);
        finalizacao = new FinalizacaoMassivaService(voalle, naVoalle, repository, transacao);
        abertura = new AberturaMassivaService(voalle, naVoalle, repository, new ChavesDeAbertura(), transacao);
        encerramento = new EncerramentoMassivaService(finalizacao, naVoalle, repository);
        atualizacao = new AtualizacaoMassivaService(voalle, naVoalle, finalizacao, repository, transacao);
        when(erp.findStatusIds(anyLong())).thenReturn(List.of(ABERTO));
    }

    protected void inserir(long protocol, long assignmentId, Long infra) {
        jdbc.update("INSERT INTO massiva_history (protocol, assignment_id, infra_protocol, infra_assignment_id)"
                + " VALUES (?, ?, ?, ?)", protocol, assignmentId, infra, infra);
    }

    protected String status(long protocol) {
        return jdbc.queryForObject("SELECT status FROM massiva_history WHERE protocol = ?", String.class, protocol);
    }

    protected int contar(String tabela) {
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela, Integer.class);
        return total == null ? 0 : total;
    }

    protected static VoalleException recusa() {
        return new VoalleException("dados invalidos", false, null);
    }

    protected static VoalleException semResposta() {
        return new VoalleException("sem resposta", true, null);
    }

    protected static JsonNode json(String texto) {
        try {
            return new ObjectMapper().readTree(texto);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException(e);
        }
    }
}
