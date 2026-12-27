# Massivas: gravação na Voalle e no MariaDB do Splitters

As rotas `/api/v1/splitters/massivas/*` recebem uma chamada do React e gravam nos dois lados: na Voalle (pelo
`massivas-service`, dono da integração) e no MariaDB do Splitters (`massiva_history` e tabelas ligadas).

Regra: se o **primeiro** lado falhar, a operação para e o segundo não é chamado. Se o **segundo** falhar, o primeiro é
desfeito. O primeiro é sempre o lado que dá para desfazer.

| Rota | 1º | 2º | Se o 2º falhar |
|---|---|---|---|
| `POST /abrir-evento`, em cada ponto de acesso e na infra | Voalle (é ela que gera o protocolo) | MariaDB | Tenta gravar mais uma vez; depois cancela o protocolo na Voalle |
| `POST /finalizar` (encerrar ou cancelar) | MariaDB, em transação ainda aberta | Voalle | `ROLLBACK`: continua "aberta" (a Voalle não reabre protocolo) |
| Afetados de cada ponto, `PATCH /{protocol}/previsao` | MariaDB, em transação ainda aberta | massivas-service | `ROLLBACK` |

Na abertura, o MariaDB é testado antes. Se estiver fora do ar, a Voalle nem é chamada.

## Abertura de um evento

`POST /abrir-evento` recebe a seleção da tela e faz tudo. A ordem:

1. Reserva os splitters, lê a lista completa de clientes no ERP e separa quem já está em outro evento. Qualquer falha
   aqui encerra o pedido sem abrir nada.
2. Abre um protocolo por ponto de acesso, já gravando a linha do histórico.
3. Registra os afetados de cada ponto, abre a infra (se pedida) e completa o histórico. Falha aqui vira
   `followUpWarning`: os protocolos já existem.

Se um ponto falhar, ele vai para `failures` e os outros são completados. Os splitters do que falhou não ficam presos.
Sem nenhum cliente, todos os protocolos abertos são encerrados (exceto evento de sistema).

Pode passar do limite de 120 s do nginx. A abertura continua, e `GET /abrir-evento/{chave}` (a `Idempotency-Key` do
pedido) diz se está `EM_ANDAMENTO`, `CONCLUIDA`, `FALHOU` ou `DESCONHECIDA`. Repetir um pedido idêntico já concluído
devolve o mesmo resultado sem abrir de novo. Esse registro fica em memória por 30 minutos.

## Quando a resposta da Voalle não chega

Um tempo esgotado não diz se ela gravou. Ao finalizar, o serviço consulta o status real em
`erp.assignment_incidents`: se já está como pedido, confirma; se está finalizado de outro jeito, desfaz e avisa; se
continua aberto ou a consulta falha, desfaz e pede conferência. Na abertura não há número de protocolo para consultar,
então a resposta manda conferir no Elleven antes de tentar de novo.

## Códigos de erro (`code` no corpo)

| Código | Estado dos dois lados |
|---|---|
| `BANCO_INDISPONIVEL` | Nada mudou (exceção: afetados e previsão, quando só o `COMMIT` falha; a mensagem pede para repetir) |
| `CLIENTES_INDISPONIVEIS` | Nada mudou: o ERP não respondeu a lista de clientes |
| `ABERTURA_EM_ANDAMENTO` | A mesma chave ainda está abrindo; consulte o resultado |
| `VOALLE_RECUSOU` | Nada mudou |
| `VOALLE_SEM_CONFIRMACAO` | MariaDB sem alteração; conferir a Voalle |
| `OPERACAO_DESFEITA` | O protocolo aberto foi cancelado na Voalle; pode tentar de novo |
| `COMPENSACAO_FALHOU` | O protocolo ficou aberto só na Voalle: cancelar no Elleven. Fica pendência em `massiva_cascade_pending` |

Nunca responder 502, 503 ou 504: o circuit breaker do gateway troca essas respostas por uma genérica.

## O que ainda pode divergir

- O serviço cair entre os dois passos (deploy ou queda do contêiner no meio de uma operação).
- Abertura sem resposta da Voalle.
- `COMPENSACAO_FALHOU`, ou `COMMIT` falhando duas vezes depois de a Voalle finalizar (`localHistoryWarning`).
- Alteração feita direto no Elleven, sem passar pelo Splitters.

Por isso a conferência periódica do backend do Splitters deve continuar ligada, como rede de segurança.

## Detalhes que não são óbvios

- O `massivas-service` cancela o protocolo na Voalle sozinho quando `POST /afetados` falha ao salvar. Depois de uma
  falha ali, este serviço consulta o ERP e copia o status para o MariaDB.
- O `massivas-service` guarda a resposta de cada `Idempotency-Key` por 2 minutos. Depois de desfazer uma abertura, a
  nova tentativa segue com outra chave (`:r1`); senão voltaria o protocolo já cancelado. Esse contador e o
  registro de aberturas ficam em memória: com mais de uma réplica, precisam ir para um lugar compartilhado.
- As cascatas entre massiva e infra rodam depois da operação principal. Falha nelas vira aviso e pendência, não erro.

## Configuração

`MASSIVA_DB_URL`, `MASSIVA_DB_USER`, `MASSIVA_DB_PASS`: mesmo banco de `MASSIVA_MYSQL_*` do `dev_ReactJS_Splitters`.
`MASSIVA_GATEWAY_URL`: `massivas-service` na rede privada (padrão) ou a origem do gateway, com
`MASSIVA_GATEWAY_USER` e `MASSIVA_GATEWAY_PASS`.

No React, `VITE_MASSIVA_SPLITTERS_SERVICE=true` liga este caminho; desligado, vale o fluxo antigo.

## Health

O MariaDB das massivas não entra no `/actuator/health`: fora do ar, só as rotas de massiva falham
(`BANCO_INDISPONIVEL`). O health do serviço depende do ERP.
