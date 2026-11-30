# Dockside ⚓

Menu de controle e overlay para o **AYN Thor** (console portátil Android de duas telas), acionado pelo botão **Guide** do controle Xbox (ou botão físico equivalente) **quando conectado ao dock/TV**.

Interface moderna estilo **Steam Big Picture** com tema **Wayfinder Glassmorphism (Frosted Glass)**, desenvolvida do zero em **Kotlin puro** usando **Android Views nativas**, sem bibliotecas de UI pesadas e com performance ultra-leve.

---

## 🚀 O que foi implementado

### 1. Design & Layout (Steam Big Picture + Glassmorphic UI)
- **Painel Lateral Esquerdo (~23% de largura da TV):** Alinhado à esquerda (`Gravity.START or Gravity.TOP`), altura total (`MATCH_PARENT`), com visual de vidro jateado escuro (`#CC0F141E`, ~80% de opacidade) e borda sutil em tom gelo (`#28FFFFFF`).
- **Dimming & Blur Nativo:** Efeito de escurecimento suave (38%) e desfoque de fundo nativo no Android 12+ (`FLAG_BLUR_BEHIND`, raio de `12dp`).
- **Card Flutuante "Em Reprodução" (Canto Superior Direito):** Mostra o app atual em primeiro plano + **temporizador da sessão** (`XX seg` / `XX min XX seg` / `XX h XX min`), faixa de mídia ativa (título/artista via `MediaSessionManager`) e dicas de atalho.
- **Diálogos Modais Centralizados:** Diálogo de Energia (Suspender, Reiniciar, Desligar com confirmação dupla) e Seletor de Apps Rápidos.

### 2. Painel Rápido Superior (Grade 3×2 de Ações Rápidas)
Grade de 6 blocos de vidro localizada logo abaixo do cabeçalho, com estado ativo indicado por iluminação e borda azul-gelo (`#5CC8FF`):
1. **Wi-Fi:** Alterna Wi-Fi via Shizuku (fallback: painel de configurações).
2. **BT (Bluetooth):** Abre as configurações de Bluetooth para parear fones/controles sem desconectar o controle principal.
3. **Carregamento Direto (Bypass Charging):** Ativa/desativa o modo de energia direta do AYN Thor.
4. **Mouse:** Ativa o Modo Mouse virtual imediatamente.
5. **Print (Screenshot):** Captura a tela do sistema.
6. **Energia:** Abre o diálogo modal de energia (Suspender / Reiniciar / Desligar).

### 3. Navegação em 3 Abas Limpas (`LB` / `RB`)
- **Aba 1 — Controles:**
  - `Continuar` (Fecha o menu)
  - `Alternar App (Alt+Tab)` (Troca instantaneamente para o último app usado)
  - `Tela Inicial` (Volta para o Home)
  - `Fechar App Atual` (`am force-stop` via Shizuku ou fallback de processo)
  - `Apps Rápidos >` (Abre sub-painel lateral à direita com os apps favoritos do usuário; pressione `A` para abrir, `X` para remover, ou selecione `+ Adicionar App` para abrir o instalador de atalhos)
- **Aba 2 — Sistema:**
  - `Volume` (Ajuste fino de 5% + Mudo, estilo `GlassSlider`)
  - `Não Perturbe (DND)` (Alterna modo Não Perturbe)
  - `Desligar Tela Interna` (Desliga o brilho da tela integrada do Thor no dock; **Regra de Segurança:** reacende a tela interna automaticamente se o dock for desconectado)
  - `Perfil de Desempenho` (Sintonia AYN Thor: *Padrão* / *Desempenho* / *Alto Desempenho*)
  - `Modo do Cooler` (Controle da ventoinha AYN Thor: *Desligado* / *Silencioso* / *Inteligente* / *Esporte* / *Personalizado*)
  - `Temporizador` (Timer de desligamento em segundo plano: *Desligado* / *30 min* / *60 min*)
- **Aba 3 — Opções:**
  - `Auto-Perfil por App` (Cria uma regra automática vinculando o app em primeiro plano ao perfil de desempenho e ventoinha atuais; aplica ao abrir o jogo e restaura o padrão ao voltar para o Launcher)
  - `Saída de Áudio` (Atalho para seletor de áudio HDMI / Bluetooth)
  - `Status do Shizuku` (Indica estado *Conectado* / *Não Autorizado* / *Não Executando* e permite solicitar permissão)

### 4. Interceptação de Mídia e Atalho de Foco (`Y` & `R2`)
- **Alternar Foco com `Y`:** Pressionar `Y` em qualquer momento alterna o foco entre o painel esquerdo e o Card de Mídia no canto superior direito (destacando a borda em azul-gelo `#5CC8FF`).
- **Gatilho Instantâneo `R2` / `RT`:** Pressionar o botão digital `R2` ou apertar o gatilho analógico `RT` (> 60% de curso com trava/latch < 20%) alterna o Play/Pause da mídia **instantaneamente**, em qualquer lugar do overlay.
- **Controles no Card de Mídia:** `LB` (Faixa Anterior), `RB` (Próxima Faixa), `A`/`R2` (Play/Pause), `Y`/`B` (Voltar o foco para o painel principal).

### 5. Modo Mouse Virtual (`MouseController.kt`)
- O analógico esquerdo move o ponteiro do mouse (tamanho compacto escalado em 1% da largura da tela).
- `RT` (`R2`) realiza o clique esquerdo (toque injetado via `dispatchGesture`).
- `LT` (`L2`) aciona o botão Voltar do sistema.
- O analógico direito rola a página suavemente.
- Ao entrar no Modo Mouse, o painel do menu se oculta e a janela remove restrições de toque para os gestos atravessarem até o jogo.

### 6. Integração Shizuku (`ShizukuHelper.kt`)
- Execução de comandos privilegiados sem necessidade de acesso Root direto:
  - `am force-stop <package>` para encerrar jogos/apps.
  - `svc power shutdown` e `svc power reboot` para desligar/reiniciar.
  - `svc wifi enable/disable` para controle de Wi-Fi.
  - `settings put system <key> <val>` para perfis de hardware e brilho do Thor.
- Fallback gracioso para APIs do sistema e shell padrão quando o Shizuku não estiver rodando.

### 7. Detecção Dinâmica de Dock e Telas (`DockDetector.kt`)
- Suporte a múltiplos monitores/TVs externos via USB-C DisplayPort (`"DP Screen"` ou IDs incrementais `#5`, `#6`, `#7`, `#16`, `#17...`).
- Filtra as telas internas calibradas do Thor (`Tela Integrada` / `#0` e `Screen-2` / `#4`) e seleciona sempre a tela externa ativa conectada mais recentemente (`.maxByOrNull { it.displayId }`).
- Registro em tempo real com `DisplayManager.DisplayListener` para atualizar o estado imediatamente.

---

## ⚠️ Problemas Conhecidos no Modo Docked (Para Investigação Futura)

Embora o aplicativo funcione perfeitamente no modo portátil/undocked (ou em modo de teste `FORCE_ON` na tela principal), o comportamento no modo **Docked conectado à TV externa (`"DP Screen"`)** possui alguns desafios específicos de navegação e compositor do Android Multi-Display que devem ser investigados ao retomar o projeto:

### 1. Roteamento de Foco e Direcionais (D-Pad / Analógico) na Tela Externa
- **Sintoma:** Os botões de ombro (`LB`/`RB`), gatilhos (`R2`) e a alternância de foco (`Y`) funcionam perfeitamente. No entanto, ao usar o direcional (D-Pad) ou o analógico esquerdo para trocar as opções do menu, a seleção navega no **launcher/app em segundo plano na tela primária do Thor (`Display #0`)**, ignorando as opções do menu overlay desenhado na TV (`Display #16`).
- **Diagnóstico:** O log do aplicativo confirma que a janela possui foco (`rootHasFocus=true`). Contudo, o `InputDispatcher` do Android em telas secundárias tende a rotear eventos direcionais de navegação de View de volta para a tela padrão do sistema (`Display #0`).
- **Linha de Investigação Futura:**
  - Testar o consumo direto e forçado de eixos/direcionais na raiz do `AccessibilityService` sem repassar ao pipeline de foco de View do Android.
  - Investigar se é necessário mover o foco global de entrada do sistema para o display externo no momento em que o overlay é aberto.

### 2. Bloco Preto Sólido no Fundo do Overlay em Displays Secundários
- **Sintoma:** Na tela principal do Thor, o fundo da janela renderiza com visual translúcido de vidro (Glassmorphism). Porém, na TV externa (`"DP Screen"`), o compositor (SurfaceFlinger) renderiza a área externa ao menu como um bloco preto sólido cobrindo o jogo/app atrás.
- **Diagnóstico:** A propriedade `dimAmount` chegou a registrar `1.0` (preto total) nos logs devido a comportamentos padrão de janelas de acessibilidade em telas extras.
- **Linha de Investigação Futura:**
  - Experimentar trocar o tipo de janela para `TYPE_APPLICATION_OVERLAY` (via permissão de sobreposição de tela `SYSTEM_ALERT_WINDOW` em vez de acessibilidade) ou usar um `Presentation` window na tela secundária.

### 3. IDs de Tela Incrementais a Cada Conexão do Dock
- **Comportamento:** A cada ciclo de conectar/desconectar o cabo USB-C DP, o Android instancia um novo objeto `Display` com ID incremental (`#5`, `#7`, `#16`, `#17`...), mantendo fixas apenas as telas internas (`#0 "Tela integrada"` e `#4 "Screen-2"`).
- **Situação:** Resolvido no `DockDetector.kt` buscando dinamicamente telas ativas com o nome `"DP Screen"` ou pegando `.maxByOrNull { it.displayId }` sem guardar IDs numéricos estáticos.

---

## 🛠️ Estrutura do Código

```
com.vini.dockside/
├── DockDetector.kt     # Detecção dinâmica de telas e dock (calibração de telas internas vs TV)
├── DocksideService.kt  # Service de Acessibilidade, captura global de teclas, rastreio de app e tempo
├── GamepadFilter.kt    # Filtro e identificação de controles Xbox (VID 0x045e/0x2020) e botões
├── KeyLog.kt           # Buffer de log em memória e saída para Logcat ("DocksideDiag")
├── MainActivity.kt     # Interface de teste/calibração e atalhos de configuração
├── MenuController.kt   # Máquina de estados das 3 abas, navegação, modais, media card e atalhos
├── MenuOverlay.kt      # Desenho da janela TYPE_ACCESSIBILITY_OVERLAY (painel, cards e modais)
├── MouseController.kt  # Lógica do ponteiro do mouse virtual, cliques e rolagem a 60 FPS
├── MouseCursorView.kt  # Desenho do gráfico do ponteiro do mouse (escalado em 1% da tela)
├── Prefs.kt            # Persistência via SharedPreferences (apps fixos, auto-perfis, configurações)
├── PrivilegedShell.kt  # Fallback de execução de comandos em shell
├── ShizukuHelper.kt    # Wrapper da API do Shizuku com reflexão e verificação de permissões
└── SystemActions.kt    # Execução de ações do sistema (volume, mídia, Shizuku, energia, Wi-Fi)
```

---

## 🔍 Como Diagnosticar e Testar (Logcat)

O projeto possui um sistema completo de telemetria e diagnóstico integrado. Para acompanhar tudo o que acontece no app em tempo real no terminal, utilize o comando:

```bash
adb logcat -s DocksideDiag
```

### Exemplos de saídas de log:
- `[win] DISPLAY`: Mostra o targetDisplay selecionado, resolução real, DPI e todas as telas ativas.
- `[win] PARAMS`: Exibe o tipo de janela, flags numéricas (`0x100`), dimAmount e raio de blur.
- `[win] Focus`: Indica se a janela do overlay possui foco real (`hasWindowFocus=true`).
- `[key]`: Registra as teclas e direcionais do controle, indicando se foram consumidas pelo overlay.

---

## 💻 Compilação e Instalação

Para compilar e instalar o projeto no AYN Thor via Gradle / ADB:

```bash
# Compilar o APK debug
./gradlew app:assembleDebug

# Instalar no aparelho conectado
./gradlew app:installDebug
```

---

## 📝 Licença
Projeto independente e original desenvolvido para o console portátil AYN Thor.
