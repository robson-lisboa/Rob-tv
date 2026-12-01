# RobTV Server — execução local no Android (Termux) ou Windows

O RobTV Server administra listas de canais autorizados. Nesta etapa ele **não recebe nem retransmite vídeo**: guarda o catálogo e publica a lista M3U/JSON para o aplicativo.

## Rodar diretamente no Android

Recomendado: instalar o Termux pela fonte oficial do projeto, preferencialmente F-Droid ou GitHub. Não misture instalações do Termux de fontes diferentes.

1. Instale o Termux: https://termux.dev/ (links oficiais de instalação).
2. Abra o Termux e atualize os pacotes:

```bash
pkg update -y && pkg upgrade -y
pkg install git unzip -y
```

3. Baixe o projeto. Uma opção simples é baixar o ZIP da branch `feature/rob-tv-server-panel` pelo navegador do celular, extrair e localizar a pasta `server`. Para usar Git:

```bash
pkg install git -y
git clone --branch feature/rob-tv-server-panel https://github.com/robson-lisboa/Rob-tv.git
cd Rob-tv/server
```

4. Inicie:

```bash
bash start-termux.sh
```

Na primeira execução, o script instala Node.js LTS se necessário e pede um usuário e uma senha forte com pelo menos 16 caracteres.

5. No navegador do próprio celular, abra:

```
http://127.0.0.1:3000
```

Os dados ficam em `$HOME/rob tv-server-data/channels.json`, fora da pasta do projeto, para não serem apagados ao atualizar o código.

## Acessar de outro aparelho na mesma rede Wi-Fi

1. Deixe o celular servidor e o outro aparelho na mesma rede Wi-Fi.
2. No Termux, em outra sessão, execute `ip -4 addr show wlan0` ou use as configurações de Wi-Fi do Android para consultar o endereço IP.
3. No outro aparelho, abra `http://IP-DO-CELULAR:3000`.
4. O link M3U será `http://IP-DO-CELULAR:3000/playlist.m3u`.

Alguns roteadores ativam isolamento entre dispositivos Wi-Fi, impedindo essa conexão.

## Manter o servidor ativo

- Mantenha o Termux aberto e não force o encerramento do aplicativo.
- O script tenta ativar o wakelock do Termux para reduzir suspensão da CPU.
- Nas configurações do Android, permita atividade em segundo plano / bateria sem restrições para o Termux, se essa opção existir no aparelho.
- O Android ainda pode encerrar o processo; não é um serviço 24 horas garantido.
- Para parar, volte ao Termux e pressione Ctrl+C.

## Endpoints

- Painel: `/`
- Verificação: `/health`
- Lista M3U: `/playlist.m3u`
- Catálogo JSON: `/api/v1/channels`

As rotas administrativas exigem usuário e senha. A lista M3U e o JSON são públicos para quem conseguir acessar o endereço local.

## Segurança e limites

- Esta configuração é local; não cria endereço público na internet nem funciona fora da rede local.
- Não abra a porta do roteador para a internet. Acesso externo exige HTTPS e uma solução segura de VPN/túnel com autenticação.
- Use somente canais e transmissões que você possui ou tem autorização para distribuir.
- A transmissão própria/licenciada será uma etapa separada.
- O telefone precisa estar ligado, conectado à rede e com o Termux executando.
- O uso prolongado pode consumir bateria e gerar aquecimento.

## Windows

Para Windows 10/11, use `start-windows.ps1` e siga as instruções acima no README do projeto.
