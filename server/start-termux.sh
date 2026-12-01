#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

cd "$(dirname "$0")"

echo "======================================"
echo "          ROBTV SERVER"
echo "======================================"
echo

if ! command -v node >/dev/null 2>&1; then
  echo "Node.js nao encontrado. Instalando..."
  pkg update -y
  pkg install nodejs-lts -y
fi

read -r -p "Usuario administrador: " ADMIN_USER
if [ -z "$ADMIN_USER" ]; then
  echo "O usuario nao pode ficar vazio."
  exit 1
fi

read -r -s -p "Senha forte (minimo 16 caracteres): " ADMIN_PASSWORD
echo
if [ "${#ADMIN_PASSWORD}" -lt 16 ]; then
  echo "A senha precisa ter pelo menos 16 caracteres."
  exit 1
fi

export ADMIN_USER ADMIN_PASSWORD
export PORT=3000
export DATA_DIR="$HOME/rob tv-server-data"
mkdir -p "$DATA_DIR"

echo
echo "RobTV Server iniciando..."
echo "No celular: http://127.0.0.1:3000"
echo "Na mesma rede Wi-Fi, use o IP do celular na porta 3000."
echo "Mantenha o Termux aberto. Ctrl+C encerra."
echo

if command -v termux-wake-lock >/dev/null 2>&1; then
  termux-wake-lock || true
fi

node server.js
