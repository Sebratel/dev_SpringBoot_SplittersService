package br.com.sebratel.splitters.painel.clientes;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository;
import br.com.sebratel.splitters.painel.massiva.HistoricoLeituraRepository.Abertas;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.PainelException.Codigo;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.Valores;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** Cliente, equipamentos em campo e os numeros gerais da rede. */
@Service
@RequiredArgsConstructor
public class ClientesService {

    private static final String TABELA_INEXISTENTE = "42P01";

    private final ConsultaPostgres erp;
    private final HistoricoLeituraRepository historico;

    /** @param conexao id da conexao (authenticationId), nao o do cadastro */
    public Map<String, Object> porConexao(String conexao) {
        return erp.listar(SqlPainel.ler("cliente"), exigirId(conexao, "ID de cliente inválido.")).stream().findFirst()
                .orElseThrow(() -> new PainelException(Codigo.NAO_ENCONTRADO, "Cliente não encontrado."));
    }

    /** @param cliente id do cadastro (clientId), nao o da conexao */
    public List<Map<String, Object>> patrimonios(String cliente) {
        return erp.listar(SqlPainel.ler("cliente-patrimonios"), exigirId(cliente, "client_id inválido."));
    }

    private static Integer exigirId(String texto, String mensagem) {
        Integer id = Valores.lerInteiro(texto);
        if (id == null || id <= 0) {
            throw PainelException.parametro(mensagem);
        }
        return id;
    }

    public Map<String, Object> equipamentos() {
        Map<String, Object> t = primeira("equipamentos-totais");
        Map<String, Object> mac = primeira("equipamentos-mac-repetido");
        return Resposta.mapa(
                "totals", Resposta.mapa(
                        "totalPatrimonies", Valores.inteiro(t.get("total_patrimonies")),
                        "distinctClients", Valores.inteiro(t.get("distinct_clients")),
                        "distinctModels", Valores.inteiro(t.get("distinct_models")),
                        "withoutSerial", Valores.inteiro(t.get("without_serial")),
                        "withoutMac", Valores.inteiro(t.get("without_mac")),
                        "duplicateMacGroups", Valores.inteiro(mac.get("dup_groups")),
                        "duplicateMacUnits", Valores.inteiro(mac.get("dup_units"))),
                "byModel", contagem("equipamentos-modelo", "model"),
                "byContractStatus", contagem("equipamentos-contrato", "status"));
    }

    private Map<String, Object> primeira(String sql) {
        return erp.listar(SqlPainel.ler(sql)).getFirst();
    }

    private List<Map<String, Object>> contagem(String sql, String campo) {
        return erp.listar(SqlPainel.ler(sql)).stream()
                .map(l -> Resposta.mapa(campo, l.get(campo), "count", Valores.inteiro(l.get("count")))).toList();
    }

    public Map<String, Object> numerosDaRede() {
        Map<String, Object> atual = primeira("estatisticas-rede");
        Abertas massivas = historico.abertas();
        return Resposta.mapa("success", true,
                "data", Resposta.mapa(
                        "catalog_equipment", atual.get("catalog_equipment"),
                        "occupied_ports", atual.get("occupied_ports"),
                        "total_port_capacity", Valores.inteiro(atual.get("total_port_capacity")),
                        "equipment_occupancy_green", Valores.inteiro(atual.get("equipment_occupancy_green")),
                        "equipment_occupancy_yellow", Valores.inteiro(atual.get("equipment_occupancy_yellow")),
                        "equipment_occupancy_red", Valores.inteiro(atual.get("equipment_occupancy_red")),
                        "olt_count", Valores.inteiro(atual.get("olt_count")),
                        "active_splitters", atual.get("catalog_equipment"),
                        "online_clients", atual.get("occupied_ports")),
                "trends", variacoes(atual, massivas));
    }

    /** Compara com a ultima captura diaria, que o servidor Node grava de manha. */
    private Map<String, Object> variacoes(Map<String, Object> atual, Abertas massivas) {
        List<Map<String, Object>> capturas;
        try {
            capturas = erp.listar("SELECT * FROM dashboard_kpi_daily ORDER BY snapshot_date DESC, captured_at DESC"
                    + " LIMIT 1");
        } catch (BadSqlGrammarException e) {
            if (TABELA_INEXISTENTE.equals(e.getSQLException().getSQLState())) {
                return null;
            }
            throw e;
        }
        if (capturas.isEmpty()) {
            return null;
        }
        Map<String, Object> base = capturas.getFirst();
        return Resposta.mapa(
                "occupied_ports_pct", variacao(atual.get("occupied_ports"), base.get("occupied_ports")),
                "active_splitters_pct", variacao(atual.get("catalog_equipment"), base.get("catalog_equipment")),
                "olt_count_pct", variacao(atual.get("olt_count"), base.get("olt_count")),
                "massiva_open_pct", variacao(massivas.massivas(), base.get("massiva_open_count")),
                "massiva_affected_open_pct", variacao(massivas.afetados(), base.get("massiva_affected_open_sum")));
    }

    static double variacao(Object atual, Object base) {
        double de = Valores.numero(base);
        double para = Valores.numero(atual);
        if (de == 0) {
            return para == 0 ? 0 : 100;
        }
        return Valores.arredondar((para - de) / de * 100, 1);
    }
}
