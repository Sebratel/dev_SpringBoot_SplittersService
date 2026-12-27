package br.com.sebratel.splitters.painel.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** O que se le no titulo do splitter: slot/PON, condominio, bloco e andar ("SLE-C-3919-3-2-10/7 - COND. X - BL A - 8°"). */
public final class TituloSplitter {

    public static final String CODIGO = "CÓDIGO[SPLT.SECUNDARIO]";
    public static final String TITULO = "SPLT.SECUNDARIO";
    public static final String CONDOMINIO = "CONDOMÍNIO";
    public static final String UNIDADE = "UNIDADE";

    private static final int CASO = Pattern.CASE_INSENSITIVE;
    private static final Pattern DIGITOS = Pattern.compile("\\d+");
    private static final Pattern PREFIXO_CONDOMINIO = Pattern.compile("\\b(?:RES|COND|ED)\\.", CASO);
    private static final Pattern NOME_CONDOMINIO = Pattern.compile("\\b(?:RES|COND|ED)\\.\\s?(.*)$", CASO);
    private static final Pattern RESIDENCIA = Pattern.compile("\\bRES\\.", CASO);
    private static final Pattern ALCAPAO = Pattern.compile("[-–]\\s*ALÇ°", CASO | Pattern.UNICODE_CASE);
    private static final Pattern SUFIXO_ANDAR = Pattern.compile("\\s*[-–]\\s*\\d{1,3}°\\s*$");
    private static final Pattern BLOCO = Pattern.compile("\\bBL(?:OCO)?\\s+([A-Z0-9]+)", CASO);
    private static final Pattern ANDAR = Pattern.compile("[-–]\\s*(\\d{1,3})°");
    private static final Pattern TERREO = Pattern.compile("[-–]\\s*T°", CASO);
    private static final Pattern APARTAMENTO = Pattern.compile("\\b(?:APARTAMENTO|APTO?)\\s*(\\d+)", CASO);

    private TituloSplitter() {
    }

    public record SlotPon(Integer slot, Integer pon) {

        static final SlotPon DESCONHECIDO = new SlotPon(null, null);

        public boolean conhecido() {
            return slot != null && pon != null;
        }
    }

    /** Dois ultimos numeros antes da primeira barra: penultimo e o slot, ultimo e a PON. */
    public static SlotPon slotPon(Object titulo) {
        String antesDaBarra = Valores.texto(titulo).split("/", 2)[0];
        List<Integer> numeros = new ArrayList<>();
        Matcher matcher = DIGITOS.matcher(antesDaBarra);
        while (matcher.find()) {
            numeros.add(Valores.lerInteiro(matcher.group()));
        }
        if (numeros.size() < 2) {
            return SlotPon.DESCONHECIDO;
        }
        return new SlotPon(numeros.get(numeros.size() - 2), numeros.getLast());
    }

    public static SlotPon slotPon(Object titulo, Object codigo) {
        SlotPon doTitulo = slotPon(titulo);
        return doTitulo.conhecido() ? doTitulo : slotPon(codigo);
    }

    /** Slot e PON de uma linha de conexao; sem numeros no titulo nem no codigo, usa as colunas do ERP. */
    public static SlotPon slotPonDaLinha(Map<String, Object> linha) {
        SlotPon lido = slotPon(linha.get(TITULO), linha.get(CODIGO));
        if (lido.conhecido()) {
            return lido;
        }
        Double slot = Valores.numeroOuNulo(linha.get("SLOT[SPLT.SECUNDARIO]"));
        Double porta = Valores.numeroOuNulo(linha.get("PORTA EXTRAÍDA[SPLT.SECUNDARIO]"));
        if (porta == null) {
            porta = Valores.numeroOuNulo(linha.get("PORTA[SPLT.PRIMARIO]"));
        }
        return new SlotPon(slot == null ? 0 : slot.intValue(), porta == null ? 0 : porta.intValue());
    }

    public static boolean condominio(Object titulo) {
        return PREFIXO_CONDOMINIO.matcher(Valores.texto(titulo)).find();
    }

    public static String tipoLocal(Object titulo) {
        return condominio(titulo) ? CONDOMINIO : UNIDADE;
    }

    public static String nomeCondominio(Object titulo) {
        Matcher matcher = NOME_CONDOMINIO.matcher(Valores.texto(titulo));
        return matcher.find() ? Valores.textoOuNulo(matcher.group(1)) : null;
    }

    /** RES. e casa: nao tem andar. */
    public static boolean residencia(Object titulo) {
        return RESIDENCIA.matcher(Valores.texto(titulo)).find();
    }

    /** Caixa no forro, posta ali a pedido: nao entra na analise de andares. */
    public static boolean alcapao(Object titulo) {
        return ALCAPAO.matcher(Valores.texto(titulo)).find();
    }

    /** Nome sem o andar, para juntar os splitters do mesmo predio. */
    public static String condominioSemAndar(Object nome) {
        return SUFIXO_ANDAR.matcher(Valores.texto(nome)).replaceAll("").trim();
    }

    /** Vale para o titulo e para o complemento do endereco do cliente. */
    public static String bloco(Object texto) {
        Matcher matcher = BLOCO.matcher(Valores.texto(texto));
        return matcher.find() ? matcher.group(1).toUpperCase(Locale.ROOT) : null;
    }

    /** {@code null} quando o titulo nao informa; terreo e 0. */
    public static Integer andar(Object titulo) {
        String texto = Valores.texto(titulo);
        if (TERREO.matcher(texto).find()) {
            return 0;
        }
        Matcher matcher = ANDAR.matcher(texto);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    /** Os primeiros digitos do apartamento: 42 e andar 4, 901 e 9, 1203 e 12. */
    public static Integer andarDoComplemento(Object complemento) {
        Matcher matcher = APARTAMENTO.matcher(Valores.texto(complemento).toUpperCase(Locale.ROOT));
        if (!matcher.find()) {
            return null;
        }
        Integer numero = Valores.lerInteiro(matcher.group(1));
        if (numero == null || numero <= 0) {
            return null;
        }
        if (numero < 10) {
            return numero;
        }
        return numero < 100 ? numero / 10 : numero / 100;
    }
}
