# Dockside

Menu de controle e overlay para o **AYN Thor** (console portátil Android de duas telas), acionado pelo botão **Guide** do controle Xbox (ou botão físico equivalente) **quando conectado ao dock/TV**.

Interface moderna estilo **Steam Big Picture** com tema **Wayfinder Glassmorphism (Frosted Glass)**, desenvolvida do zero em **Kotlin puro** usando **Android Views nativas**, sem bibliotecas de UI pesadas e com performance ultra-leve.

---

## Funcionalidades Implementadas

### 1. Espelhamento Nativo e Correção do Modo Docked (`Display #0`)
- **Fix do Fundo Preto e Foco:** O overlay é renderizado na tela principal (`Display.DEFAULT_DISPLAY` / `#0`). O compositor SurfaceFlinger do AYN Thor espelha nativamente a tela `#0` para a TV externa (`DP Screen`).
- Garante foco total dos direcionais (D-Pad e analógico esquerdo), elimina travamentos no app em segundo plano e renderiza o tema de vidro translúcido sem blocos pretos na TV.

### 2. Proteção Anti-Kill LMKD (Foreground Service + OOM Score -1000)
- **Foreground Service Silencioso:** O `DocksideService` opera como um serviço em primeiro plano com canal de notificação discreto (`IMPORTANCE_MIN`).
- **Proteção OOM e Doze Privilegiada:** Ao iniciar e ao detectar conexão ao dock, executa automaticamente via shell nativo:
  - `dumpsys deviceidle whitelist +com.vini.dockside` (isenção do Doze/idle).
  - `echo -1000 > /proc/$pid/oom_score_adj` (imunidade contra o Low Memory Killer do Android ao executar jogos pesados de PC/Steam via GameNative e GameHub).

### 3. Backend Privilegiado Nativo AYN Thor (Sem Shizuku)
- **Shizuku Removido:** Dependências e permissões do Shizuku foram completamente removidas do projeto.
- **`ThorNativeShell`:** Execução direta de comandos privilegiados de sistema/sysfs no firmware nativo do AYN Thor (com fallback para `su` se enraizado).
- **Log de Verificação:** Todos os comandos registram código de saída, `stdout` e `stderr` no `KeyLog` para verificação imediata das ações de hardware.

### 4. Painel Rápido Superior (Grade 3×2 de Ações Rápidas)
1. **Wi-Fi:** Alterna Wi-Fi diretamente via comando de shell (`svc wifi enable/disable`).
2. **BT (Bluetooth):** Exibe estado ativo do Bluetooth (iluminado em azul-gelo `#5CC8FF` quando ligado) e atalho para configurações de pareamento.
3. **Energia Direta:** Ativa/desativa o modo de bypass de bateria (`charging_bypass`).
4. **Limite 80%:** Ativa/desativa a trava de carga da bateria em 80% (`charge_limit_80` / `charge_control_limit_max`).
5. **Mouse:** Ativa o Modo Mouse virtual imediatamente.
6. **Desligar:** Abre o diálogo modal de energia (Suspender / Reiniciar / Desligar).

### 5. Layout Rebalanceado em 3 Abas (`LB` / `RB`)
- **Aba 1 — Controles (5 itens):**
  - `Continuar` (Fecha o overlay)
  - `Alternar App (Alt+Tab)` (Troca instantânea para o último app)
  - `Tela Inicial` (Volta para o Launcher)
  - `Fechar App Atual` (`am force-stop` via shell nativo)
  - `Apps Rápidos >` (Abre sub-painel com apps favoritos fixados e modal `+ Adicionar App`)
- **Aba 2 — Sistema (5 itens):**
  - `Volume` (Ajuste fino de 5% + Mudo, estilo `GlassSlider`)
  - `Saída de Áudio` (Atalho para seletor de áudio HDMI / Bluetooth)
  - `Desligar Tela Interna` (Zera o brilho da tela integrada do Thor; **Regra de Segurança:** reacende a tela automaticamente ao desconectar o dock)
  - `Perfil de Desempenho` (Alterna entre *Padrão*, *Desempenho* e *Alto Desempenho* com verificação de leitura/read-back `[perf]` e regra de segurança de cooler)
  - `Modo do Cooler` (Controle da ventoinha: *Desligado*, *Silencioso*, *Inteligente*, *Esporte*, *Personalizado*; com indicação visual de bloqueio térmico quando ativo)
- **Aba 3 — Opções (6 itens + 1 condicional):**
  - `Não Perturbe (DND)` (Alterna modo DND do sistema)
  - `Temporizador` (Timer de desligamento: *Desligado*, *30 min*, *60 min*)
  - `Auto-Perfil por App` (Vincula perfis de desempenho e cooler ao pacote do jogo em primeiro plano)
  - `Proteção Térmica` (Monitora temperatura do SoC; a partir de 85 °C força cooler no modo *Esporte* e bloqueia trocas manuais por 2 minutos)
  - `Somente Controle Xbox (P1)` (Isola o controle interno do Thor para o controle Xbox ser reconhecido como P1; **Regra de Segurança:** reativa o controle interno automaticamente se o Xbox desconectar ou o dock for removido)
  - `HUD de Telemetria` (Exibe pílula flutuante no canto inferior direito apenas enquanto o overlay está aberto)
  - `Mini-Pad PC >` (Aparece **apenas** quando o app em primeiro plano pertence ao *GameNative*, *GameHub* ou *DroidDeck*)

### 6. Card Flutuante de Mídia (`DocksideMediaListener`)
- **Suporte a MediaSession:** Integração via `NotificationListenerService` (`DocksideMediaListener`) permitindo capturar sessões ativas do Spotify, YouTube, Crunchyroll, etc.
- **Design de Alto Contraste:** Card flutuante escuro e opaco (`#E00F141E` / `#F0162030` focado com borda `#5CC8FF`), legível em qualquer fundo de tela (incluindo fundos brancos).
- **Controles Reativos:** Botões visuais `[LB] ◄◄`, `[A/R2] ▶/❚❚` (atualizado em tempo real) e `[RB] ►►`. Pressionar `Y` alterna o foco para o card; `R2` alterna play/pause de qualquer ponto do overlay.
- **Permissão Simplificada:** Prompt amigável em diálogo de inicialização na `MainActivity` para autorizar o acesso a notificações em um clique.

### 7. Modo Mouse Virtual (`MouseController.kt`)
- Analógico esquerdo move o ponteiro (escalado em 1% da tela) a 60 FPS, `RT`/`R2` executa clique/toque, `LT`/`L2` aciona o botão Voltar e o analógico direito realiza rolagem suave de página.
- Ao ativar, esconde o painel do menu e limpa a opacidade/desfoque da janela (`FLAG_NOT_TOUCHABLE`), mantendo a tela do jogo 100% visível.

---

## Estrutura do Código

```
com.vini.dockside/
├── DockDetector.kt          # Detecção dinâmica de telas e estado do dock
├── DocksideMediaListener.kt # NotificationListenerService para acesso a MediaSessions
├── DocksideService.kt       # AccessibilityService, Foreground Service, proteção OOM e monitor térmico
├── GamepadFilter.kt         # Filtro e identificação de controles Xbox (VID 0x045e/0x2020)
├── KeyLog.kt                # Buffer de log em memória e saída Logcat ("DocksideDiag")
├── MainActivity.kt          # Interface de teste/calibração e solicitação de permissão de mídia
├── MenuController.kt        # Máquina de estados das 3 abas, navegação, modais, media card e Mini-Pad PC
├── MenuOverlay.kt           # Desenho da janela TYPE_ACCESSIBILITY_OVERLAY (painel, cards, HUD e modais)
├── MouseController.kt       # Lógica do ponteiro do mouse virtual, cliques e rolagem a 60 FPS
├── MouseCursorView.kt       # Desenho do gráfico do ponteiro do mouse (1% da tela)
├── Prefs.kt                 # Persistência via SharedPreferences (perfis, atalhos, opções)
├── PrivilegedShell.kt       # Executância de comandos shell no backend nativo do AYN Thor
└── SystemActions.kt         # Ações de hardware (perfil com read-back, cooler, tela, bypass, limite 80%, mídia)
```

---

## Diagnóstico e Telemetria (Logcat)

Para acompanhar os logs de execução do Dockside em tempo real via terminal:

```bash
adb logcat -s DocksideDiag
```

### Tags de Log Principais:
- `[win]`: Estado de janelas, telas e foco (`hasWindowFocus=true`).
- `[key]`: Captura e roteamento de teclas e direcionais do controle.
- `[oom]`: Status da promoção a Foreground Service e ajuste do `oom_score_adj`.
- `[perf]`: Troca e verificação de leitura (read-back) do perfil de desempenho do Thor.

---

## Compilação e Instalação

Para compilar e instalar o APK no AYN Thor via Gradle / ADB:

```bash
# Compilar o APK debug
./gradlew app:assembleDebug

# Instalar no aparelho conectado
./gradlew app:installDebug
```

---

## Licença
Projeto independente e original desenvolvido para o console portátil AYN Thor.
