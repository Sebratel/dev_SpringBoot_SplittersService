package br.com.sebratel.splitters.massiva.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Configuracao da gravacao dupla de massivas (Voalle + MariaDB do Splitters).
 *
 * @param gatewayUrl         quem grava na Voalle: o massivas-service (rede privada) ou a origem do gateway
 * @param gatewayUser        usuario Basic, so quando {@code gatewayUrl} aponta para o gateway
 * @param gatewayPass        senha Basic, idem
 * @param connectTimeout     limite para conectar
 * @param readTimeout        limite para a resposta da Voalle
 * @param statusEncerrado    incident_status_id de "Encerrado" na Voalle
 * @param statusCancelado    incident_status_id de "Cancelado" na Voalle
 * @param tentativasConsulta quantas vezes consultar o ERP quando a resposta da Voalle nao chegou
 * @param intervaloConsulta  espera entre essas consultas
 */
@ConfigurationProperties("integracao.massivas")
public record MassivaProperties(
        String gatewayUrl,
        String gatewayUser,
        String gatewayPass,
        Duration connectTimeout,
        Duration readTimeout,
        int statusEncerrado,
        int statusCancelado,
        int tentativasConsulta,
        Duration intervaloConsulta) {

    public boolean usaBasicAuth() {
        return gatewayUser != null && !gatewayUser.isBlank() && gatewayPass != null && !gatewayPass.isBlank();
    }
}
