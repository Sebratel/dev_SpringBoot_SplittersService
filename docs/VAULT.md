# Segredos no HashiCorp Vault (stage)

Em stage, o serviço pode ler as suas variáveis do Vault, no boot, em vez do Portainer. Na stack ficam só
`VAULT_ROLE_ID` e `VAULT_SECRET_ID`. É o mesmo modelo do gateway (`docs/VAULT.md` de lá).

## Como funciona

- O perfil `vault` liga sozinho quando `VAULT_ROLE_ID` está na stack (`docker-compose-stage.yml`). Sem ele, nada muda.
- Autenticação por **AppRole** (`splitters-service-staging`), com leitura apenas em `secret/data/splitters-service/staging` (KV v2).
  O AppRole do gateway não serve: ele só lê os segredos do gateway.
- As chaves têm o **mesmo nome das variáveis** (`ERP_DB_PASS`, `ONU_DB_PASS`...). Todas as que a stack fornece podem ir para o Vault.
- Para cada chave: vale o Vault; se ela não existir lá, a variável da stack; se também não existir, o padrão do `application.yml`.
  Uma chave que existe **vazia** no Vault também vence: não crie chaves vazias.
- Vault inacessível, selado ou AppRole inválido: o serviço **não sobe**. Depois de reiniciar o host ou o Vault, faça o
  unseal antes. Se o Vault cair com o serviço já em execução, nada acontece: os segredos só são lidos no boot.

## Configuração (uma vez)

A ordem importa: enquanto `VAULT_ROLE_ID` não estiver na stack, o serviço continua com as variáveis do Portainer.

**1. Política e AppRole**, com um token de administrador do Vault:

```bash
vault policy write splitters-service-staging - <<'POLICY'
path "secret/data/splitters-service/staging" {
  capabilities = ["read"]
}
POLICY

vault write auth/approle/role/splitters-service-staging \
  token_policies=splitters-service-staging token_ttl=1h token_max_ttl=4h
```

**2. Valores.** Na stack `dev_springboot_splittersservice` do Portainer, em *Environment variables → Advanced mode*, copie
tudo e rode no PowerShell. O comando troca o texto copiado pelo JSON do Vault, sem mostrar valores e sem as chaves vazias:

```powershell
$j=[ordered]@{}; Get-Clipboard | ForEach-Object { if ($_ -match '^([A-Z][A-Z0-9_]*)=(.+)$' -and $Matches[1] -notlike 'VAULT_*') { $n=$Matches[1]; $j[$n]=$Matches[2] -replace '^(["''])(.*)\1$','$2' } }; $j | ConvertTo-Json -Compress | Set-Clipboard; "Chaves: $($j.Keys -join ', ')"
```

O comando tira as aspas em volta dos valores: o Docker as ignora, mas o Vault as guardaria como parte da senha.

Grave pelo console do container do Vault no Portainer (`/bin/ash`), que é HTTPS; a tela do Vault em stage é HTTP. No
console, cole com **Ctrl+Shift+V** (Ctrl+V não cola):

```sh
export VAULT_ADDR=http://127.0.0.1:8200
read -rs VAULT_TOKEN; export VAULT_TOKEN    # cole o token e Enter
read -rs J; printf %s "$J" | vault kv put -mount=secret splitters-service/staging -    # cole o JSON e Enter
unset J VAULT_TOKEN
```

Depois limpe a área de transferência (`Set-Clipboard ' '`).

**3. IDs do AppRole:**

```bash
vault read  -field=role_id   auth/approle/role/splitters-service-staging/role-id
vault write -f -field=secret_id auth/approle/role/splitters-service-staging/secret-id
```

**4. Stack.** Acrescente `VAULT_ROLE_ID` e `VAULT_SECRET_ID`, **mantendo** as outras variáveis, e faça "Pull and redeploy".
O log do serviço deve mostrar `The following 1 profile is active: "vault"`.

**5. Limpeza.** Com o serviço no ar pelo Vault, remova da stack as outras variáveis e faça novo redeploy.

**Voltar atrás:** antes da limpeza, basta remover `VAULT_ROLE_ID` da stack e fazer redeploy.

## Trocar um segredo

Edite a chave no Vault (ou `vault kv patch -mount=secret splitters-service/staging CHAVE=valor`) e reinicie o serviço.

## Variável nova

Variável nova no `docker-compose-stage.yml` precisa da linha correspondente em `application-vault.yml`; o `VaultConfigTest` falha se faltar.

## Nomes que sobrepõem o Vault

O Spring lê a variável `ELLEVEN_CLIENT_ID` como se fosse a configuração `elleven.client-id`, e variável de ambiente
vence os arquivos, inclusive o que busca no Vault. Uma variável vazia criada pelo compose apagava o segredo.

- No compose, segredo vai sem `=` (`- ELLEVEN_CLIENT_ID`): só existe no container se estiver na stack.
- Nas configurações, o nome fica debaixo de `integracao.` (ex.: `integracao.elleven.client-id`), que não coincide com
  nenhuma variável. O `VariaveisVaziasTest` falha se uma configuração nova voltar a coincidir.
