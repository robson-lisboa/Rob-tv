$ErrorActionPreference = "Stop"

Write-Host ""
Write-Host "======================================" -ForegroundColor Cyan
Write-Host "          ROBTV SERVER" -ForegroundColor Cyan
Write-Host "======================================" -ForegroundColor Cyan
Write-Host ""

$node = Get-Command node -ErrorAction SilentlyContinue
if (-not $node) {
    Write-Host "Node.js nao foi encontrado." -ForegroundColor Red
    Write-Host "Instale a versao LTS em https://nodejs.org/ e abra este script novamente."
    Read-Host "Pressione Enter para sair"
    exit 1
}

$version = (& node --version).TrimStart("v").Split(".")[0]
if ([int]$version -lt 20) {
    Write-Host "Este servidor precisa do Node.js 20 ou superior." -ForegroundColor Red
    Read-Host "Pressione Enter para sair"
    exit 1
}

$user = Read-Host "Crie o usuario administrador"
if ([string]::IsNullOrWhiteSpace($user)) {
    Write-Host "O usuario nao pode ficar vazio." -ForegroundColor Red
    exit 1
}

$securePassword = Read-Host "Crie uma senha forte (minimo 16 caracteres)" -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
try {
    $password = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
}

if ($password.Length -lt 16) {
    Write-Host "A senha precisa ter pelo menos 16 caracteres." -ForegroundColor Red
    exit 1
}

$env:ADMIN_USER = $user
$env:ADMIN_PASSWORD = $password
$env:PORT = "3000"
$env:DATA_DIR = Join-Path $PSScriptRoot "data"

Write-Host ""
Write-Host "Servidor iniciado. Mantenha esta janela aberta." -ForegroundColor Green
Write-Host "No computador: http://localhost:3000"
Write-Host "Para acessar pelo celular, use o IPv4 deste computador na porta 3000."
Write-Host "Pressione Ctrl+C para encerrar."
Write-Host ""

Set-Location $PSScriptRoot
node .\server.js
