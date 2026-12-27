package br.com.sebratel.splitters.massiva.integration;

import jakarta.servlet.http.HttpServletRequest;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * Quem opera. O nginx do Splitters fala com o gateway por um usuario de sistema, entao o nome da pessoa (ja
 * conferido na sessao) vem em {@code X-Splitters-User}; quem usa JWT direto no gateway vem em {@code X-User-*}.
 */
public final class OperadorAtual {

    public static final String SPLITTERS_USER = "X-Splitters-User";

    private static final String ADMIN = "X-Splitters-Admin";

    private OperadorAtual() {
    }

    /** Os X-User-* vem primeiro: o gateway apaga os enviados pelo cliente, o X-Splitters-User nao. */
    public static String nome(HttpServletRequest request, String informado) {
        for (String header : new String[]{"X-User-Name", "X-User-Email", SPLITTERS_USER}) {
            String valor = request.getHeader(header);
            if (valor != null && !valor.isBlank()) {
                return decodificar(valor);
            }
        }
        return informado;
    }

    /** Posto pelo nginx do Splitters depois de conferir a sessao; so o valor exato vale. */
    public static boolean admin(HttpServletRequest request) {
        return "true".equals(request.getHeader(ADMIN));
    }

    private static String decodificar(String valor) {
        try {
            return URLDecoder.decode(valor, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return valor;
        }
    }
}
