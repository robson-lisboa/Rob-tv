# RobTV Server — painel inicial

Primeira etapa do servidor do RobTV: painel web para cadastrar canais, importar uma lista M3U autorizada e publicar o catálogo em formato M3U ou JSON para o aplicativo.

## Recursos desta versão

- Painel administrativo responsivo.
- Cadastro, edição e exclusão de canais.
- Importação de conteúdo M3U (a importação substitui o catálogo atual).
- Ativação/desativação de canais pelo campo `enabled` na API administrativa.
- Lista M3U pública em `/playlist.m3u`.
- Catálogo JSON público em `/api/v1/channels`.
- Proteção das rotas administrativas com usuário e senha HTTP Basic.

## Executar localmente

Requer Node.js 20 ou superior.

1. Entre na pasta `server`.
2. Configure as variáveis de ambiente:

```bash
export ADMIN_USER=admin
export ADMIN_PASSWORD='use-uma-senha-forte-com-16-caracteres-ou-mais'
export PORT=3000
npm start
```

3. Abra `http://localhost:3000`.

No Windows PowerShell:

```powershell
$env:ADMIN_USER="admin"
$env:ADMIN_PASSWORD="coloque-uma-senha-forte-com-16-caracteres"
$env:PORT="3000"
npm start
```

O painel solicitará usuário e senha na primeira operação administrativa.

## Publicar no Render

- Crie um novo Web Service conectado ao repositório `robson-lisboa/Rob-tv`.
- Escolha Docker como ambiente.
- Configure **Root Directory** como `server`.
- Configure as variáveis `ADMIN_USER` e `ADMIN_PASSWORD` no painel do Render.
- Adicione um Persistent Disk montado em `/app/data` para preservar o catálogo entre implantações.
- O serviço escuta a porta definida pela variável `PORT`.

Não publique senha no GitHub. Use sempre HTTPS no servidor hospedado. Sem disco persistente, o arquivo JSON pode ser perdido em reinicializações ou novas implantações.

## Endereços

- Painel: `/`
- Verificação: `/health`
- Lista M3U: `/playlist.m3u`
- API para o aplicativo: `/api/v1/channels`

A API pública e a lista M3U expõem os endereços de transmissão cadastrados. Cadastre somente streams que você possui ou tem autorização para distribuir.

## Próxima etapa

Integrar o RobTV Android com o endereço do servidor, adicionar autenticação por dispositivo e, em uma etapa separada, desenvolver ingestão/transcodificação e entrega de transmissões próprias/licenciadas. Esta versão **não retransmite nem hospeda vídeo**: ela administra o catálogo e distribui os endereços cadastrados.
