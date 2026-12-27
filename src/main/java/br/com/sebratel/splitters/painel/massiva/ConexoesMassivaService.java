package br.com.sebratel.splitters.painel.massiva;

import br.com.sebratel.splitters.painel.db.ConsultaPostgres;
import br.com.sebratel.splitters.painel.db.SqlPainel;
import br.com.sebratel.splitters.painel.support.PainelException;
import br.com.sebratel.splitters.painel.support.Resposta;
import br.com.sebratel.splitters.painel.support.TituloSplitter;
import br.com.sebratel.splitters.painel.support.TituloSplitter.SlotPon;
import br.com.sebratel.splitters.painel.support.Valores;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Conexoes atingidas por uma massiva: ponto de acesso, slot, PON e, se escolhidos, splitters. */
@Service
@RequiredArgsConstructor
public class ConexoesMassivaService {

    private static final String CONEXAO = "ID CONEXAO[CLIENTE]";
    private static final String USUARIO = "USUÁRIO[CLIENTE]";
    private static final String PONTO_DE_ACESSO =
            "COALESCE(NULLIF(base.\"PONTO DE ACESSO CODE\", ''), base.\"PONTO DE ACESSO\")";
    private static final String ORDEM =
            " ORDER BY base.\"ID[SPLT.SECUNDARIO]\" ASC, base.\"PORTA SPLITTER[SPLT.SECUNDARIO]\" ASC";
    private static final Set<String> SIM = Set.of("1", "true", "t", "s", "sim", "y", "yes");
    private static final int AMOSTRA = 50;

    private final ConsultaPostgres erp;

    /** Cliente ligado numa das PONs do evento; so quem tem {@code notificavel()} entra nos afetados. */
    public record ClienteDaRota(String ap, SlotPon pon, String pppoe, Long contrato, boolean corporativo) {

        public boolean notificavel() {
            return !pppoe.isEmpty() && contrato != null && contrato > 0;
        }
    }

    /** PON escolhida na tela. Sem codigos, vale a PON inteira. */
    private static final class Rota {
        private final String ap;
        private final int slot;
        private final int pon;
        private final Set<String> splitters = new HashSet<>();
        private boolean ponInteira;

        Rota(String ap, int slot, int pon) {
            this.ap = ap;
            this.slot = slot;
            this.pon = pon;
        }

        void incluir(Collection<String> codigos) {
            if (codigos.isEmpty()) {
                ponInteira = true;
            }
            splitters.addAll(codigos);
        }

        boolean contem(Map<String, Object> linha, SlotPon slotPon) {
            return ap.equals(pontoDeAcesso(linha)) && slotPon.slot() == slot && slotPon.pon() == pon
                    && (ponInteira || splitters.contains(canonico(linha.get(TituloSplitter.CODIGO)))
                    || splitters.contains(canonico(linha.get(TituloSplitter.TITULO))));
        }
    }

    private record Rotas(int recebidas, List<Rota> validas, List<Integer> invalidas) {

        List<String> pontosDeAcesso() {
            return validas.stream().map(rota -> rota.ap).distinct().toList();
        }
    }

    public List<Map<String, Object>> rotas() {
        List<Map<String, Object>> rotas = erp.listar(SqlPainel.ler("massiva-rotas"));
        for (Map<String, Object> rota : rotas) {
            SlotPon lido = TituloSplitter.slotPon(rota.get("splitterTitle"), rota.get("splitterCode"));
            rota.put("slot", lido.conhecido() ? lido.slot() : Valores.inteiro(rota.get("slot")));
            rota.put("port", lido.conhecido() ? lido.pon() : Valores.inteiro(rota.get("port")));
        }
        return rotas;
    }

    public List<Map<String, Object>> listar(String ap, String slotInformado, String ponInformada, String codigos) {
        List<String> filtros = new ArrayList<>(List.of("base.\"" + CONEXAO + "\" IS NOT NULL"));
        List<Object> valores = new ArrayList<>();
        if (!Valores.texto(ap).isEmpty()) {
            valores.add(Valores.texto(ap));
            filtros.add(PONTO_DE_ACESSO + " = $" + valores.size());
        }
        List<String> splitters = Valores.csv(codigos);
        if (!splitters.isEmpty()) {
            valores.add(splitters);
            filtros.add("base.\"" + TituloSplitter.CODIGO + "\" = ANY($" + valores.size() + ")");
        }
        List<Map<String, Object>> linhas = erp.listarComRetentativa(
                sql(String.join(" AND ", filtros)) + ORDEM, valores.toArray());
        Integer slot = Valores.lerInteiro(slotInformado);
        Integer pon = Valores.lerInteiro(ponInformada);
        if (slot == null || pon == null) {
            return linhas;
        }
        return linhas.stream()
                .filter(linha -> new SlotPon(slot, pon).equals(TituloSplitter.slotPonDaLinha(linha))).toList();
    }

    public Map<String, Object> listarLote(JsonNode corpo) {
        Rotas rotas = lerRotas(corpo);
        List<Map<String, Object>> linhas = rotas.recebidas() == 0 ? List.of() : buscar(rotas, ORDEM);
        return Resposta.mapa("success", true, "count", linhas.size(), "data", linhas,
                "ignoredInvalidRoutes", rotas.invalidas().size(), "invalidRouteIndexes", rotas.invalidas(),
                "totalRoutesReceived", rotas.recebidas(), "uniqueRoutesProcessed", rotas.validas().size(),
                "uniqueApsProcessed", rotas.pontosDeAcesso().size());
    }

    /** So contagens e uma amostra: a lista completa fica para a hora de abrir. */
    public Map<String, Object> resumirLote(JsonNode corpo) {
        Rotas rotas = lerRotas(corpo);
        List<Map<String, Object>> linhas = rotas.recebidas() == 0 ? List.of() : buscar(rotas, "");
        Set<String> conexoes = new HashSet<>();
        Set<String> usuarios = new HashSet<>();
        long corporativos = 0;
        for (Map<String, Object> linha : linhas) {
            conexoes.add(Valores.texto(linha.get(CONEXAO)));
            usuarios.add(Valores.texto(linha.get(USUARIO)).toLowerCase(Locale.ROOT));
            if (corporativo(linha)) {
                corporativos++;
            }
        }
        conexoes.remove("");
        usuarios.remove("");
        return Resposta.mapa("success", true,
                "counts", Resposta.mapa("total", linhas.size(), "pppoe", usuarios.size(),
                        "corporate", corporativos, "uniqueAuthIds", conexoes.size()),
                "sample", linhas.stream().limit(AMOSTRA).toList());
    }

    /** Lista completa para a abertura, com as mesmas regras de {@link #listarLote}. */
    public List<ClienteDaRota> clientes(JsonNode corpo) {
        Rotas rotas = lerRotas(corpo);
        if (rotas.recebidas() == 0) {
            return List.of();
        }
        return buscar(rotas, ORDEM).stream().map(linha -> new ClienteDaRota(pontoDeAcesso(linha),
                TituloSplitter.slotPonDaLinha(linha), Valores.texto(linha.get(USUARIO)),
                Valores.inteiroOuNulo(linha.get("CONTRATO ID[CLIENTE]")), corporativo(linha))).toList();
    }

    private static boolean corporativo(Map<String, Object> linha) {
        return SIM.contains(Valores.texto(linha.get("CORPORATIVO")).toLowerCase(Locale.ROOT));
    }

    /** Uma consulta para todos os pontos de acesso; slot, PON e splitter sao conferidos em memoria. */
    private List<Map<String, Object>> buscar(Rotas rotas, String ordem) {
        List<Map<String, Object>> linhas = erp.listarComRetentativa(
                sql("base.\"" + CONEXAO + "\" IS NOT NULL AND " + PONTO_DE_ACESSO + " = ANY($1)") + ordem,
                rotas.pontosDeAcesso());
        Map<String, Map<String, Object>> unicas = new LinkedHashMap<>();
        for (Map<String, Object> linha : linhas) {
            SlotPon slotPon = TituloSplitter.slotPonDaLinha(linha);
            if (rotas.validas().stream().anyMatch(rota -> rota.contem(linha, slotPon))) {
                unicas.putIfAbsent(Valores.texto(linha.get(CONEXAO)) + "|"
                        + Valores.texto(linha.get(TituloSplitter.CODIGO)) + "|"
                        + Valores.texto(linha.get("PORTA SPLITTER[SPLT.SECUNDARIO]")), linha);
            }
        }
        return new ArrayList<>(unicas.values());
    }

    private static String sql(String filtro) {
        return "SELECT base.* FROM (" + SqlPainel.ler("base") + ") base WHERE " + filtro;
    }

    private static Rotas lerRotas(JsonNode corpo) {
        JsonNode itens = corpo.path("routes");
        if (!itens.isArray()) {
            throw PainelException.parametro("Body deve incluir \"routes\" (array de rotas).");
        }
        Map<String, Rota> rotas = new LinkedHashMap<>();
        List<Integer> invalidas = new ArrayList<>();
        for (int i = 0; i < itens.size(); i++) {
            JsonNode item = itens.get(i);
            String ap = primeiro(item, "apCode", "apId");
            Integer slot = Valores.lerInteiro(primeiro(item, "slot", "slotOlt"));
            Integer pon = Valores.lerInteiro(primeiro(item, "port", "porta", "portOlt"));
            if (ap.isEmpty() || slot == null || pon == null) {
                invalidas.add(i);
                continue;
            }
            List<String> codigos = Valores.textos(item.path("splitterCodes"));
            rotas.computeIfAbsent(ap + "|" + slot + "|" + pon, chave -> new Rota(ap, slot, pon))
                    .incluir(codigos == null ? List.of() : codigos.stream().map(ConexoesMassivaService::canonico)
                            .filter(codigo -> !codigo.isEmpty()).toList());
        }
        if (rotas.isEmpty() && !itens.isEmpty()) {
            throw new PainelException(HttpStatus.BAD_REQUEST, "PARAMETRO_INVALIDO",
                    "Nenhuma rota válida recebida no lote.", Map.of("invalidRouteIndexes", invalidas), null);
        }
        return new Rotas(itens.size(), new ArrayList<>(rotas.values()), invalidas);
    }

    private static String primeiro(JsonNode item, String... campos) {
        for (String campo : campos) {
            if (item.hasNonNull(campo)) {
                return Valores.texto(item.get(campo));
            }
        }
        return "";
    }

    private static String pontoDeAcesso(Map<String, Object> linha) {
        String codigo = Valores.texto(linha.get("PONTO DE ACESSO CODE"));
        return codigo.isEmpty() ? Valores.texto(linha.get("PONTO DE ACESSO")) : codigo;
    }

    /** Ignora caixa, acento e pontuacao. */
    static String canonico(Object valor) {
        return Valores.semAcento(Valores.texto(valor)).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
