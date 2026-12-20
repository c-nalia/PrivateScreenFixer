param(
    [switch]$auto,
    [switch]$novaAssinatura
)

$ErrorActionPreference = "Stop"

# Support dashed flags passed from .bat (--auto, --nova-assinatura)
foreach ($arg in $args) {
    if ($arg -eq "--auto") { $auto = $true }
    if ($arg -eq "--nova-assinatura") { $novaAssinatura = $true }
}

$ProjectRoot = Split-Path -Parent $PSScriptRoot
Set-Location $ProjectRoot

$BuildMutex = New-Object System.Threading.Mutex($false, "Global\PrivateScreenFixerBuildLock")
if (-not $BuildMutex.WaitOne(0)) {
    Write-Host "Outra compilacao do PrivateScreenFixer ja esta rodando em paralelo! Aguarde a outra janela terminar." -ForegroundColor Yellow
    exit 1
}

$ToolsDir = Join-Path $ProjectRoot ".tools"
$DistDir = Join-Path $ProjectRoot "dist"
$KeystoreDir = Join-Path $ProjectRoot "keystore"

New-Item -ItemType Directory -Force -Path $ToolsDir | Out-Null
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
New-Item -ItemType Directory -Force -Path $KeystoreDir | Out-Null

function Write-Step($msg) {
    Write-Host "`n>> $msg" -ForegroundColor Cyan
}

function Download-File($url, $dest) {
    Write-Host "   Baixando: $url" -ForegroundColor DarkGray
    & curl.exe -fL --retry 3 -o $dest $url
    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao baixar $url"
    }
}

# ------------------------------------------------------------
# 1. Garantir JDK 17
# ------------------------------------------------------------
Write-Step "Verificando Java JDK 17..."
$JavaHome = $null

if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\javac.exe"))) {
    $verOut = & (Join-Path $env:JAVA_HOME "bin\javac.exe") -version 2>&1 | Out-String
    if ($verOut -match "javac (17|21)\.") {
        $JavaHome = $env:JAVA_HOME
    }
}

if (-not $JavaHome) {
    $LocalJdkBase = Join-Path $ToolsDir "jdk"
    $ExistingJdk = Get-ChildItem -Path $LocalJdkBase -Directory -Filter "jdk-17*" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $ExistingJdk) {
        New-Item -ItemType Directory -Force -Path $LocalJdkBase | Out-Null
        $JdkZip = Join-Path $ToolsDir "temurin-jdk17.zip"
        Write-Host "   JDK 17 nao encontrado no sistema. Baixando OpenJDK 17 portatil (apenas na 1a vez)..." -ForegroundColor Yellow
        Download-File "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse" $JdkZip
        Write-Host "   Extraindo OpenJDK 17..." -ForegroundColor DarkGray
        & tar.exe -xf $JdkZip -C $LocalJdkBase
        Remove-Item $JdkZip -Force -ErrorAction SilentlyContinue
        $ExistingJdk = Get-ChildItem -Path $LocalJdkBase -Directory -Filter "jdk-17*" | Select-Object -First 1
    }
    if (-not $ExistingJdk) {
        throw "Nao foi possivel localizar o OpenJDK 17 extraido."
    }
    $JavaHome = $ExistingJdk.FullName
}

$env:JAVA_HOME = $JavaHome
$env:PATH = "$JavaHome\bin;$env:PATH"
Write-Host "   JDK ativo: $JavaHome" -ForegroundColor Green

# ------------------------------------------------------------
# 2. Garantir Android SDK (cmdline-tools + platform 34 + build-tools 34.0.0)
# ------------------------------------------------------------
Write-Step "Verificando Android SDK..."
$SdkRoot = $null
$CandidateSdks = @(
    $env:ANDROID_HOME,
    $env:ANDROID_SDK_ROOT,
    (Join-Path $env:LOCALAPPDATA "Android\Sdk"),
    (Join-Path $ToolsDir "android-sdk")
)

foreach ($cand in $CandidateSdks) {
    if ($cand -and (Test-Path (Join-Path $cand "platforms\android-34"))) {
        $SdkRoot = $cand
        break
    }
}

if (-not $SdkRoot) {
    $SdkRoot = Join-Path $ToolsDir "android-sdk"
    New-Item -ItemType Directory -Force -Path $SdkRoot | Out-Null
    $SdkManager = Join-Path $SdkRoot "cmdline-tools\latest\bin\sdkmanager.bat"

    if (-not (Test-Path $SdkManager)) {
        $CmdZip = Join-Path $ToolsDir "cmdline-tools.zip"
        $TmpExtract = Join-Path $ToolsDir "cmdline-extract"
        Remove-Item $TmpExtract -Recurse -Force -ErrorAction SilentlyContinue
        New-Item -ItemType Directory -Force -Path $TmpExtract | Out-Null

        Write-Host "   Android SDK nao encontrado. Baixando Android Command-Line Tools oficiais (apenas na 1a vez)..." -ForegroundColor Yellow
        Download-File "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip" $CmdZip
        & tar.exe -xf $CmdZip -C $TmpExtract
        Remove-Item $CmdZip -Force -ErrorAction SilentlyContinue

        $LatestDir = Join-Path $SdkRoot "cmdline-tools\latest"
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $LatestDir) | Out-Null
        Remove-Item $LatestDir -Recurse -Force -ErrorAction SilentlyContinue
        Move-Item (Join-Path $TmpExtract "cmdline-tools") $LatestDir
        Remove-Item $TmpExtract -Recurse -Force -ErrorAction SilentlyContinue
    }

    $env:ANDROID_HOME = $SdkRoot
    $env:ANDROID_SDK_ROOT = $SdkRoot

    Write-Host "   Aceitando licencas e instalando Android SDK Platform 34 e Build-Tools 34.0.0..." -ForegroundColor Yellow
    $yesFile = Join-Path $ToolsDir "yes.txt"
    Set-Content -Path $yesFile -Value (("y`r`n") * 30) -Encoding ASCII
    & cmd.exe /c "`"`"$SdkManager`" `"--sdk_root=$SdkRoot`" --licenses < `"$yesFile`"`"" | Out-Null
    & cmd.exe /c "`"`"$SdkManager`" `"--sdk_root=$SdkRoot`" `"platform-tools`" `"platforms;android-34`" `"build-tools;34.0.0`" < `"$yesFile`"`""
    $sdkExit = $LASTEXITCODE
    Remove-Item $yesFile -Force -ErrorAction SilentlyContinue
    if ($sdkExit -ne 0 -or -not (Test-Path (Join-Path $SdkRoot "platforms\android-34"))) {
        throw "Falha ao instalar pacotes do Android SDK."
    }
}

$env:ANDROID_HOME = $SdkRoot
$env:ANDROID_SDK_ROOT = $SdkRoot
$EscapedSdk = $SdkRoot.Replace("\", "/")
Set-Content -Path (Join-Path $ProjectRoot "local.properties") -Value "sdk.dir=$EscapedSdk" -Encoding UTF8
Write-Host "   Android SDK ativo: $SdkRoot" -ForegroundColor Green

# ------------------------------------------------------------
# 3. Garantir Gradle 8.7
# ------------------------------------------------------------
Write-Step "Verificando Gradle 8.7..."
$GradleBase = Join-Path $ToolsDir "gradle"
$GradleBin = Join-Path $GradleBase "gradle-8.7\bin\gradle.bat"

if (-not (Test-Path $GradleBin)) {
    New-Item -ItemType Directory -Force -Path $GradleBase | Out-Null
    $GradleZip = Join-Path $ToolsDir "gradle-8.7-bin.zip"
    Write-Host "   Baixando Gradle 8.7 portatil (apenas na 1a vez)..." -ForegroundColor Yellow
    Download-File "https://services.gradle.org/distributions/gradle-8.7-bin.zip" $GradleZip
    & tar.exe -xf $GradleZip -C $GradleBase
    Remove-Item $GradleZip -Force -ErrorAction SilentlyContinue
}
Write-Host "   Gradle ativo: $GradleBin" -ForegroundColor Green

# ------------------------------------------------------------
# 4. Assinatura do APK (Keystore privada ignorada pelo .gitignore)
# ------------------------------------------------------------
Write-Step "Configurando assinatura do APK (ignorada pelo Git)..."
$KeystoreFile = Join-Path $KeystoreDir "release.jks"
$KeystorePropsFile = Join-Path $KeystoreDir "keystore.properties"

if ($novaAssinatura) {
    Remove-Item $KeystoreFile -Force -ErrorAction SilentlyContinue
    Remove-Item $KeystorePropsFile -Force -ErrorAction SilentlyContinue
}

if (-not (Test-Path $KeystoreFile) -or -not (Test-Path $KeystorePropsFile)) {
    Remove-Item $KeystoreFile -Force -ErrorAction SilentlyContinue
    $KeyAlias = "psf_release"
    $StorePass = ""
    $OwnerName = "PrivateScreenFixer"

    if (-not $auto) {
        Write-Host ""
        Write-Host "   Nenhuma assinatura local encontrada em keystore\ (pasta protegida pelo .gitignore)." -ForegroundColor Yellow
        Write-Host "   Voce pode informar suas credenciais para assinar o APK ou pressionar ENTER para gerar automaticamente." -ForegroundColor Gray

        $inAlias = Read-Host "   Alias da chave [Enter = psf_release]"
        if (-not [string]::IsNullOrWhiteSpace($inAlias)) { $KeyAlias = $inAlias.Trim() }

        $inOwner = Read-Host "   Seu Nome / Autor do certificado [Enter = PrivateScreenFixer]"
        if (-not [string]::IsNullOrWhiteSpace($inOwner)) { $OwnerName = $inOwner.Trim() }

        while ($true) {
            $inPass = Read-Host "   Senha da assinatura (min. 6 caracteres) [Enter = gerar automatica]"
            if ([string]::IsNullOrWhiteSpace($inPass)) {
                break
            }
            if ($inPass.Length -ge 6) {
                $StorePass = $inPass
                break
            }
            Write-Host "   A senha precisa ter pelo menos 6 caracteres." -ForegroundColor Red
        }
    }

    if ([string]::IsNullOrWhiteSpace($StorePass)) {
        $chars = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        $rng = New-Object System.Random
        $StorePass = -join (1..20 | ForEach-Object { $chars[$rng.Next(0, $chars.Length)] })
    }

    $CleanCn = ($OwnerName -replace '[,="/\\]', '')
    if ([string]::IsNullOrWhiteSpace($CleanCn)) { $CleanCn = "PrivateScreenFixer" }

    $KeytoolExe = Join-Path $JavaHome "bin\keytool.exe"
    & $KeytoolExe -genkeypair -v `
        -keystore $KeystoreFile `
        -storetype PKCS12 `
        -alias $KeyAlias `
        -keyalg RSA `
        -keysize 2048 `
        -validity 10000 `
        -storepass $StorePass `
        -keypass $StorePass `
        -dname "CN=$CleanCn, O=PrivateScreenFixer, C=BR" | Out-Null

    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $KeystoreFile)) {
        throw "Falha ao gerar o arquivo de assinatura keystore\release.jks"
    }

    $PropsContent = @(
        "storeFile=keystore/release.jks",
        "storePassword=$StorePass",
        "keyAlias=$KeyAlias",
        "keyPassword=$StorePass"
    ) -join "`r`n"
    Set-Content -Path $KeystorePropsFile -Value $PropsContent -Encoding UTF8
    Write-Host "   Nova assinatura criada e salva localmente em keystore\ (protegida pelo .gitignore)." -ForegroundColor Green
} else {
    Write-Host "   Reutilizando assinatura local existente em keystore\release.jks" -ForegroundColor Green
}

# ------------------------------------------------------------
# 5. Compilar APK Release Assinado
# ------------------------------------------------------------
Write-Step "Compilando APK Release..."
try {
    & $GradleBin assembleRelease --no-daemon --console=plain --offline
    if ($LASTEXITCODE -ne 0) {
        Write-Host "   Cache offline incompleto; compilando online..." -ForegroundColor DarkGray
        & $GradleBin assembleRelease --no-daemon --console=plain
    }
    if ($LASTEXITCODE -ne 0) {
        throw "Erro durante a compilacao Gradle."
    }
} finally {
    if ($BuildMutex) {
        try { $BuildMutex.ReleaseMutex() } catch {}
        $BuildMutex.Dispose()
    }
}

$CandidateApks = @(
    (Join-Path $env:TEMP "PrivateScreenFixer-build\app\outputs\apk\release\app-release.apk"),
    (Join-Path $ProjectRoot "app\build\outputs\apk\release\app-release.apk")
)

$BuiltApk = $null
foreach ($cand in $CandidateApks) {
    if (Test-Path $cand) {
        $BuiltApk = $cand
        break
    }
}

if (-not $BuiltApk) {
    throw "APK compilado nao foi encontrado na pasta de saida do Gradle."
}

$FinalApk = Join-Path $DistDir "PrivateScreenFixer.apk"
Copy-Item -Path $BuiltApk -Destination $FinalApk -Force

$SizeMb = [Math]::Round(((Get-Item $FinalApk).Length / 1MB), 2)

Write-Host ""
Write-Host "============================================================" -ForegroundColor Green
Write-Host "  APK COMPILADO E ASSINADO COM SUCESSO!" -ForegroundColor Green
Write-Host "  Arquivo: $FinalApk" -ForegroundColor White
Write-Host "  Tamanho: $SizeMb MB" -ForegroundColor Gray
Write-Host "============================================================" -ForegroundColor Green
Write-Host "Envie o arquivo 'dist\PrivateScreenFixer.apk' para o seu celular (WhatsApp, Telegram, Cabo USB ou Quick Share) e instale!" -ForegroundColor Cyan
