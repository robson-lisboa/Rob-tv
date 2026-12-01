# RobTV Server — execução local no Windows

O RobTV Server é um painel para administrar uma lista de canais autorizados. Nesta etapa ele **não recebe nem retransmite vídeo**: guarda os dados dos canais e publica a lista M3U/JSON para o aplicativo.

## Requisitos

- Windows 10 ou 11.
- Node.js 20 ou superior instalado.
- Computador e celular conectados à mesma rede Wi-Fi para acesso local.

## Iniciar no Windows

1. Baixe o projeto pelo GitHub em **Code → Download ZIP** e extraia a pasta.
2. Abra a pasta extraída e entre em `server`.
3. Clique com o botão direito em `start-windows.ps1` e escolha **Executar com PowerShell**. Se o Windows bloquear o script, abra o PowerShell nessa pasta e execute:

```powershell
powershell -ExecutionPolicy Bypass -File .\start-windows.ps1
```

4. Informe um nome de usuário e uma senha forte com pelo menos 16 caracteres. A senha será solicitada sem aparecer na tela.
5. Mantenha a janela do PowerShell aberta enquanto usar o servidor.
6. No próprio computador, abra `http://localhost:3000`.

Os canais são gravados em `server/data/channels.json` e permanecem salvos quando o servidor é fechado normalmente.

## Abrir o painel no celular pela mesma rede Wi-Fi

1. Deixe o servidor rodando no computador.
2. No Windows, abra o Prompt de Comando e execute `ipconfig`.
3. Procure o **Endereço IPv4** da conexão Wi-Fi, por exemplo `192.168.0.15`.
4. No navegador do celular, conectado ao mesmo Wi-Fi, abra `http://192.168.0.15:3000`, trocando pelo IPv4 mostrado no seu computador.
5. Se o Firewall do Windows perguntar, permita o Node.js somente em redes privadas.

O endereço M3U será `http://IP-DO-COMPUTADOR:3000/playlist.m3u`. O JSON será `http://IP-DO-COMPUTADOR:3000/api/v1/channels`.

## Endpoints

- Painel: `/`
- Verificação: `/health`
- Lista M3U: `/playlist.m3u`
- Catálogo JSON: `/api/v1/channels`

As rotas administrativas exigem usuário e senha. A lista M3U e o JSON são públicos para quem conseguir acessar o endereço local.

## Limitações importantes

- O computador precisa ficar ligado e o processo Node.js precisa continuar aberto.
- O endereço local funciona apenas na rede local; não é um endereço público da internet.
- Reiniciar o roteador pode alterar o IPv4 do computador.
- Não exponha a porta 3000 diretamente à internet. Para acesso externo será necessário configurar hospedagem ou uma solução segura de VPN/túnel, HTTPS e autenticação adequada.
- Cadastre somente canais e transmissões que você possui ou tem autorização para distribuir.
- Esta versão administra catálogo e URLs. A transmissão própria/licenciada será desenvolvida em uma etapa separada.
