# PrivateScreenFixer

Aplicativo Android open-source para **compensar visualmente o recorte circular do leitor de digital na tela** em celulares que usam **película privativa** (como o **Samsung Galaxy S24 Ultra** e outros aparelhos com sensor ultrassônico ou óptico sob o display).

Como muitas películas privativas escurecem a tela inteira exceto na área circular do sensor biométrico, aquela "bolinha clara/branca" no meio-inferior da tela pode incomodar durante o uso. O **PrivateScreenFixer** cria um filtro circular calibrável ao nível de pixel exatamente sobre o recorte físico — e **só exibe a bolinha quando o aparelho está desbloqueado**.

---

## ✨ Principais Recursos

- **Alinhamento Pixel a Pixel (`1 px`)**: D-Pad com passo ajustável (`1px`, `2px`, `5px`, `20px`), repetição ao segurar, entrada numérica exata para `X`, `Y` e `Diâmetro`, além de ajuste independente de largura/altura oval e suavização radial da borda (*feather*).
- **Calibração Guiada Passo a Passo (Sem Teoria de Cores)**:
  - Isola primeiro o ponto de **cores escuras** e o ponto de **cores claras** (compressão de contraste de 2 pontos para abafar o excesso de luz no branco sem pesar em temas escuros);
  - Acende isoladamente os subpixels **Vermelho**, **Verde** e **Azul** da tela OLED perguntando apenas *"A bolinha está mais clara ou mais escura?"*;
  - Mantém intacta a posição pixel a pixel já salva.
- **Efeito de Película Privativa Virtual na Bolinha**:
  - Inclui **Malha Privativa (Xadrez)**, **Micro-Persiana Vertical Anti-Moiré** (calibrada para evitar ondas coloridas em matrizes *Diamond Pentile* como a do S24 Ultra) e **Fosco Orgânico Anti-Brilho**, usando micro-pontos `#000000` que quebram a "luz viva" de vidro liso em fundos claros e ficam 100% invisíveis em fundos escuros.
- **Contraste Dinâmico em Tempo Real (Opcional)**: no Modo Avançado (Acessibilidade Android 11+), amostra um anel externo ao redor do recorte para aumentar automaticamente o escurecimento em telas brancas e zerar qualquer elevação de cinza em telas pretas AMOLED.
- **Calibrador Flutuante & Tela Cheia de Teste**:
  - **Tela Branca / Cores de Teste**: fundo em tela cheia (branco puro, tons de cinza, leitura, azul, AMOLED) para igualar o tom exato da película.
  - **Painel Flutuante**: permite alinhar a bolinha diretamente por cima de qualquer aplicativo real e travar a posição.
- **Cor, Escurecimento e Presets Ópticos**: presets prontos (*Fumê Neutro*, *Película Fria Azulada*, *Película Grafite Quente*, *Modo Escuro*, *Leitura*, *Clarear*) + ajuste fino **RGB**, **código Hex (`#RRGGBB`)**, opacidade em passos de `0.5%` e compensação opcional do anel refrativo da borda.
- **Visível Somente Desbloqueado**: oculta instantaneamente na tela de bloqueio e no *Always-On Display* (AOD) para nunca interferir na leitura da digital ao desbloquear.
- **Física Presa ao Vidro (Rotação & Resolução)**:
  - Acompanha automaticamente rotações de `90° / 180° / 270°` em vídeos e jogos em tela cheia, sem deslocar quando a barra de status some.
  - Escala automaticamente caso você alterne a resolução do sistema entre **FHD+** e **QHD+** (ex.: Samsung One UI no Galaxy S24 Ultra).
- **Toque 100% Livre no Android 12, 13, 14 e 15**: respeita automaticamente o limite de *touch pass-through* do `InputDispatcher` no modo padrão e inclui **Modo Avançado Opcional (Acessibilidade)** para opacidade até `100%` e regras automáticas por aplicativo.
- **Perfis de Uso & Pausa Rápida (15s)**:
  - Perfis rápidos (*Uso Claro / Dia*, *Apps Escuros / Noite*, *Vídeos e Jogos*, *Leitura*) + criação de perfis próprios.
  - Alternância automática opcional pelo **Tema Claro/Escuro** do Android ou adaptação suave pelo **brilho da tela**.
  - Botão **"Pausar 15s (Digital)"** na notificação silenciosa e **Bloco nas Configurações Rápidas** do Android para autenticar apps de banco com 1 toque.
  - **Regras por Aplicativo**: oculte automaticamente em apps de banco ou aplique um perfil específico para cada app.

---

## 🛠️ Como Compilar o APK no Windows (1 Clique)

Não é necessário instalar o Android Studio manualmente. Basta executar:

```bat
compilar_apk.bat
```

O script `compilar_apk.bat`:
1. Verifica (e baixa de forma portátil em `.tools/`, se necessário) o **OpenJDK 17**, **Gradle 8.7** e o **Android SDK 34**;
2. Solicita suas credenciais para gerar uma **assinatura local privada** (ou gera uma automaticamente se você pressionar `Enter`), salvando em `keystore/` (**totalmente ignorado pelo `.gitignore`**);
3. Compila e assina o APK final pronto para instalar em:
   ```text
   dist\PrivateScreenFixer.apk
   ```

> **Dica para Samsung Galaxy S24 Ultra (One UI 6.1 / 7):**
> Caso o recurso *Bloqueador Automático (Auto Blocker)* da Samsung esteja ativo ao instalar um APK fora da Play Store, desative temporariamente em *Configurações → Segurança e privacidade → Bloqueador automático*.

---

## 🗂️ Estrutura Modular do Código

Projeto organizado para fácil leitura, manutenção e contribuição:

```text
app/src/main/java/com/privatescreenfixer/app/
├── config/
│   └── AppDefaults.kt              # Constantes padrão, limites e presets ópticos
├── model/
│   └── SpotConfig.kt               # Modelos de dados (Geometria, Estilo, Perfis, Regras, JSON)
├── storage/
│   └── ConfigRepository.kt         # Persistência, gerenciamento de perfis e Export/Import JSON
├── overlay/
│   ├── DisplayCoordinates.kt       # Matemática de rotação física (0/90/180/270°) e escala FHD+/QHD+
│   ├── SpotOverlayView.kt          # Renderização Canvas anti-aliased, degradê radial e anel de borda
│   ├── OverlayEngine.kt            # Motor WindowManager, detecção de bloqueio/AOD e touch pass-through
│   └── FloatingCalibrator.kt       # Mini-painel flutuante para calibração sobre outros apps
├── service/
│   ├── OverlayForegroundService.kt # Serviço em segundo plano e escuta de desbloqueio em tempo real
│   ├── SpotAccessibilityService.kt # Modo opcional por-aplicativo e opacidade irrestrita
│   └── QuickToggleTileService.kt   # Botão na central de Configurações Rápidas do Android
├── receiver/
│   └── BootReceiver.kt             # Inicialização automática após reiniciar o aparelho
└── ui/
    ├── UiKit.kt                    # Componentes reutilizáveis e botões com repetição contínua
    ├── MainActivity.kt             # Tela principal de calibração, cores e perfis
    ├── TestBackdropDialog.kt       # Tela cheia imersiva de fundos brancos/coloridos para calibração
    └── AppRulesDialog.kt           # Seletor de regras individuais por aplicativo instalado
```

---

## 🔒 Segurança para GitHub

O arquivo `.gitignore` já está configurado para **nunca enviar ao Git**:
- Builds e APKs compilados (`dist/`, `build/`, `app/build/`, `*.apk`, `*.aab`);
- Chaves de assinatura e credenciais salvas (`keystore/`, `*.jks`, `*.keystore`, `keystore.properties`);
- Ferramentas portáteis baixadas pelo compilador (`.tools/`, `local.properties`).

---

## 📄 Licença

Distribuído sob a licença [MIT](LICENSE).
