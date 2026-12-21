# Plano de execução — porting GLYPHCHEMY → Community (Gboard 18.8.3)

Data: 21/12/2026. Implementador: Sonnet, uma tarefa por sessão/commit. Este documento é a
versão executável do *Plano mestre atualizado* (catálogo de seis blocos). **Escopo = catálogo
do plano mestre. Não adicionar itens descobertos no upstream.** Itens marcados "Excluído" no
plano mestre não aparecem aqui.

## 0. Estado de partida

| Item | Valor |
|---|---|
| Branch de trabalho | PR de consolidação (substitui #48/#49/#50); base `main` 3.12.14 |
| Conteúdo | Blocos 00–04 parciais + correção P0 de identidade do editor (`8d4a5a5`) |
| APK alvo | `18.8.3.1022711984-release-arm64-v8a`, versionCode 176125038 |
| Upstream fixado | `assc0d3r/GLYPHCHEMY@bd812fc` (v1.5.3). HEAD atual do upstream: `723d58f2` (1.5.11) |
| Validação física | Nenhum item novo validado. CI verde ≠ aprovado |

### Recursos que tornam o trabalho barato

1. **Smali completo do APK alvo dentro do upstream**: `rea-1883-release-smali/` (mesmo
   versionCode 176125038). Clonar `https://github.com/assc0d3r/glyphchemy` (`--depth 1`,
   `GIT_LFS_SKIP_SMUDGE=1`) e verificar *todo* alvo obfuscado com `grep` antes de usá-lo.
   Exemplo: `grep -n "onStartInputView" rea-1883-release-smali/smali/pki.smali`.
2. **Mesma base de código**: o upstream também é um fork de `dev.jason.gboardpatches`; os
   arquivos portam quase literalmente. Diferenças obrigatórias estão na receita (§2).
3. **Compilação local sem Gradle** (o Gradle exige o token do registro Morphe, ausente na
   nuvem): ver §2.6.

## 1. Regras fixas (valem para todas as tarefas)

- Um item do catálogo por commit; mensagem com o ID do catálogo e o que **não** foi feito.
- Nunca mudar comportamento aprovado fisicamente: At-Mention (aprender/sugerir), Flick Case
  **para cima** = inverte a capitalização atual. Não exigir flick para baixo.
- Nada de texto do usuário em logs (só metadados: pacote, IDs, contadores, estados).
- Toda feature nova: desligada por padrão, toggle em Configurações Community, chave coberta
  pelo backup (`GboardPatchesBackupManager`), falha de binding = feature inativa + `println`
  de aviso no patch, nunca crash.
- Sem dependências binárias pré-compiladas de terceiros (`.mpe`, `.dex` prontos). Portar fonte
  ou não portar.
- Não fazer merge, release ou tag. Não fechar/reabrir PR para disparar CI.
- Ao terminar cada tarefa: rodar §2.6, push, esperar o CI do PR; se falhar, corrigir antes da
  próxima tarefa.

## 2. Receita de port (padrão Community)

Use como modelo os commits `f204982` (bloco 02) e `0aa7239` (AMOLED settings).

1. **Runtime Java** em `extensions/extension/src/main/java/dev/jason/gboardpatches/extension/<feature>/`.
   Copiar do upstream (`extension/extensions/<extension|gintype>/src/main/java/...`) e ajustar o
   pacote. Ler preferências via `GboardFlagRuntimeContext.preferencesOrNull(...)` (ver
   `rambler/RamblerEnhancementsSettings.java`).
2. **ABI**: cada método chamado do bytecode precisa de uma entrada em
   `patches/.../shared/runtimeabi/RuntimeAbi.kt` (`RuntimeCallId`) e é emitido só via
   `RuntimeCallEmitter.invoke(...)`. Nunca escrever `invoke-static` cru com nome de classe.
3. **Patch Kotlin** em `patches/.../gboard/features/<feature>/`. Resolver alvos:
   - preferir alvos revisados já usados pela Community (`GboardMethodTarget`,
     `GboardManualIncognitoTargets`, `Profile.*` de `GboardVersionBindings`);
   - senão, por forma (strings/assinatura), como `RamblerDynamicResolver.kt`;
   - nome obfuscado só depois de conferir no smali de §0.
   - Hooks de saída de métodos `void`: `applyVoidExitLifecycleDelegate` /
     `applyVoidExitTargetSafeDelegate` (`shared/GboardLifecycleDelegate.kt`).
   - Hooks em SoftKey: adicionar uma entrada ao enum `GboardSoftKeyFamilyFeature`
     (`shared/GboardSoftKeyFamilyComposer.kt`) e usar `gboardSoftKeyFamilyFeaturePatch`.
     Não criar um segundo hook em `SoftKeyView`.
4. **Registro**: adicionar o patch ao `dependsOn` do guarda-chuva certo em
   `registry/GboardPatchRegistry.kt` (os itens 02–04 estão em `gboardEditingAccessPointsPatch`).
5. **Configurações**: linha em `GboardEditingAccessPointsSettingsFeature.java` (seções
   Typing/Appearance) ou página própria como `rambler/RamblerSettingsPages.java`. Strings em PT-BR.
6. **Verificação local** (o Gradle não roda na nuvem):
   ```
   AJ=/opt/android-sdk/platforms/android-36/android.jar
   javac -proc:none -d /tmp/out -cp $AJ -sourcepath extensions/extension/src/main/java <arquivos alterados>
   ```
   Para testes unitários sem Robolectric: compilar stubs mínimos de `android.*` usados no caminho
   testado e rodar JUnit 4 (`junit-4.13.2.jar` + `hamcrest-core-1.3.jar` do Maven Central).
   Escrever também o teste Robolectric real em `extensions/extension/src/test/java/...`
   (`@RunWith(RobolectricTestRunner.class) @Config(sdk = 33, manifest = Config.NONE)`), que o
   CI executa. O Kotlin só é validado pelo CI: revisar imports e tipos com cuidado.
7. **Testes de contrato** quando houver padrão: `patches/src/test/.../registry/*ContractTest.kt`.

## 3. Ordem de execução

| Fase | Tarefas | Pré-condição |
|---|---|---|
| A — P0 | A1–A5 | nenhuma |
| B — fechamento 01/02 | B1–B6 | A1 |
| C — 03–04 pendentes | C1–C9 | A1, CI verde |
| D — bloco 05 | D1–D3 | 00–04 estabilizados **e** aprovação do usuário |
| E — backlog final | E1–E3 | D ou liberação explícita |

---

## Fase A — P0 (perda silenciosa e identidade de build)

### A1. Identidade inequívoca do build *(pré-requisito de todos os testes físicos)*
Problema: o MPP de revisão é `0.0.0-review.<run>` sem SHA. Na coleta de 21/12 o APK instalado
continha o `VoiceTools` antigo, e não foi possível dizer qual commit estava testado.
1. `.github/workflows/validate-patch-bundle.yml`: usar a versão
   `0.0.0-review.${{ github.run_number }}+${GITHUB_SHA::7}`. Antes, checar se o
   `PatchListGenerator`/Morphe aceita `+`; se não aceitar, usar `-g<sha7>`. Manter o nome do
   artefato coerente com o passo de upload.
2. Gravar o SHA no bundle: constante gerada no build (`gradle.properties`/`-P`), exposta numa
   linha "Build" da página Sobre (`features/about/GboardAboutPageResourcePatch.kt`) e logada
   uma vez no primeiro `onStartInputView` (`RamblerEditorSession.onInputViewStarted`), com tag
   `GboardPatchesBuild`.
3. Aceite: o usuário lê o SHA em Configurações → Sobre e ele é igual ao HEAD do PR.

### A2. Rambler — confirmação sem start-of-speech (adendo 21/12, P0-1)
Fatos (log `01_Rambler.log` 339–432): OK → `stopListeningVoice(STOP_LISTENING)` →
`RamblerUiManager.handleIdlingState():118 "Calling cancellation due to closing without
start-of-speech"` → abort. Não há prova de causa.
1. **Primeiro instrumentar, não corrigir.** Contadores por sessão, logados no fim da sessão
   (tag `RamblerSession`, só números): frames de áudio entregues, pico/RMS agregado (sem
   amostras), heartbeat recebido, start-of-speech, resultado final, motivo do fim. Encontrar os
   callbacks em `smali/fiu.smali` (`AgenticDictationExtension`) pelas strings
   `onVoiceStart`, `onStartOfSpeech`, `onListeningStop`, `abortVoiceSession`. Achar
   `RamblerUiManager.handleIdlingState` por string e confirmar a classe no smali.
2. Só com dados de uma nova coleta: se houve áudio útil e não houve start-of-speech, trocar o
   cancelamento imediato no fechamento por "finalizar e aguardar resultado" com prazo limitado
   (≤ 3 s, configurável internamente). Sem áudio útil, mostrar um Toast acionável ("Nenhuma fala
   detectada — verifique o microfone"). Proibido: fabricar `onStartOfSpeech`, desabilitar
   cancelamentos em geral, gravar PCM.
3. Aceite: teste físico com fala curta + OK; teste sem fala + OK mostra o aviso.

### A3. Rambler — validação da correção de identidade (`8d4a5a5`)
Já implementado: identidade via `onStartInputView`/`getCurrentInputEditorInfo`;
`onVoiceStop`/`onVoiceError` deixam de cancelar; o getter é resolvido na interface `pfg`
(`l()`); `pff.l()` sempre `null` → fallback para o serviço; Toast quando não insere.
Falta (teste físico, roteiro para o usuário):
1. Termux → ChatGPT → ditar → inserido no ChatGPT; histórico rotulado `com.openai.chatgpt`.
2. Três ditados seguidos no mesmo campo.
3. Ditar e trocar de app antes do resultado → não insere no outro app; Toast; texto no histórico.
4. Cancelar deliberadamente → nada inserido, sem Toast.
5. Coletar `logcat -s RamblerSession` e anexar.
Pendência de desenho (adendo P0-2): resultado final que chega **depois** do
`abortVoiceSession` por RELOAD não passa pelo commit e hoje não vai ao histórico. Só
implementar se a coleta mostrar texto final válido perdido: hook no recebimento do resultado
final em `fiu` → `VoiceHistory.add` com o pacote da sessão original, sem commit.

### A4. Writing Tools — instrumentação por estilo (P0 do adendo)
Relato: só Revisão funciona; Reescrever falha; Simpático devolve o original; demais sem
resultado. Não há causa conhecida.
1. Em `rambler/RamblerWritingToolsRuntime.java` / `writingtools/GboardAiWritingToolsRuntime.java`,
   logar por requisição (tag `WritingToolsTrace`): ID de sessão, estilo, template/modelo, envio,
   cancelamento, callback, nº de drafts, se o draft é igual à entrada (booleano, sem texto),
   resultado do render. Os pontos de entrada já hookados estão em `RuntimeAbi.kt`
   (`RAMBLER_PREPARE_SERVER_PROMPT`, `RAMBLER_RECOVER_PARSED_DRAFTS`,
   `RAMBLER_ON_MAIN_PANEL_REQUEST_STYLE`...).
2. Pedir ao usuário uma coleta com cada estilo isolado e com trocas consecutivas, sempre com o
   mesmo texto controlado.
3. Corrigir só com base na coleta. Não atribuir a causa à rede/modelo/parser sem evidência.

### A5. Writing Tools — Manage
O stack (`BadTokenException` em `VoiceTools.menu`) é de build antigo; o HEAD usa
`GboardPatchesSettingsActivity` + `EXTRA_OPEN_RAMBLER_PROMPTS`. Ação: nenhuma mudança de
código. Incluir no roteiro físico após A1 (abrir Manage a partir do chip) e confirmar pelo SHA.

## Fase B — fechamento dos itens 01/02

### B1. Clean Links (ID 14) — falha no `/aclk`
`clipboard/links/ClipboardLinkCleaner.java` já trata `googleadservices.com/.../aclk` e
`/aclk?...&adurl=`. O relato de falha pode ser de build antigo.
1. Adicionar casos de teste em `ClipboardLinkCleanerTest` com URLs reais do relato (host
   `www.google.com/aclk`, `adurl` url-encoded e duplamente encodado, `adurl` não no fim).
2. Verificar todas as rotas: pill do clipboard, histórico, sugestão Termux
   (`clipboard/termux/TermuxClipboardSuggestion.java`) e "copiar original" (o original integral
   precisa ficar preservado). Listar onde cada rota chama o cleaner; adicionar onde faltar.
3. Aceite físico com A1: colar a URL `/aclk` → destino limpo; parâmetros funcionais mantidos.

### B2. Learn Typed Words (ID 67) — journal e backup
1. Incluir o store de `learnwords/WordStore.java` no `GboardPatchesBackupManager` (novo
   `BackupModuleDescriptor`, seguindo os existentes). Respeitar `LOCAL_ONLY_KEYS` se o dado for
   sensível: decidir e documentar no commit.
2. "Journal": confirmar se o aprendizado passa pelo `JournalingInputConnection`/`TypingAssist`
   (bloco 03) e não duplica eventos. Teste unitário.

### B3. At-Mention (IDs 05/06) — CRUD
Sem alterar aprender/sugerir (aprovado). Adicionar página "Gerenciar @menções" (listar,
adicionar, editar, remover) sobre `atmention/AtMentionStore.java`, no padrão de
`RamblerSettingsPages` (`historyEntry`). Backup do store.

### B4. Voice Corrections (ID 86) — import/export
Em `RamblerSettingsPages`: exportar/importar JSON do dicionário (`RamblerMuseStatsBridge`),
respeitando o limite de 500, com deduplicação e relatório (adicionados/ignorados).

### B5. Remove Translate Limit (ID 92)
Só teste físico (> 200 caracteres) após A1. Nenhum código.

### B6. Hidden flags nativas do 01/81 (Toolbar & Revert Extras)
`RamblerEnhancementsSettings.override()` já força `agentic_dictation_enable_auto_parallel_retry`,
`enable_rambler_al_toolbar_overflow_menu` e `rambler_preserve_rewritten_text_on_revert`. Conferir
na UI se os três estão expostos e funcionam. "Direct Quick Paste"
(`enable_system_clipboard_direct_paste_for_quick_paste`) está listado no plano mestre como
tratado junto ao 02: adicionar o toggle no mesmo `override()`, seguindo o padrão.

## Fase C — itens pendentes 03–04

Para cada item: upstream @ `bd812fc` (conferir o mesmo arquivo no HEAD 1.5.11 e preferir a
versão mais nova só se ela corrigir algo da 18.8.3).

### C1. Custom Hold Popups (ID 21)
- Upstream: `src/main/kotlin/dev/srwi/gintype/patches/gboard/features/customholdpopups/*.kt`
  (264 LOC) e `extension/extensions/gintype/src/main/java/dev/srwi/gintype/extension/customholdpopups/`
  (4 arquivos, ~3,6k LOC: Runtime, Settings, SettingsFeature, EditorDialog).
- O hook do upstream usa `SoftKeyView.setSoftKeyDef(SoftKeyDef, J)Z` + seleção/dismiss do
  popup. Na Community, usar o compositor SoftKey (enum novo `CUSTOM_HOLD_POPUPS`, ordem antes de
  `HIDE_LONG_PRESS_ACCENTS` = 250 para os dois não brigarem). Hooks de seleção/dismiss do popup:
  localizar no smali e verificar.
- Interação obrigatória: `hidelongpressaccents` e `longpressquickactions` já mexem no long-press.
  Teste unitário da composição (popups customizados + acentos ocultos).
- Pacote destino: `extension/customholdpopups/`. Licença GPLv3 (GinType): manter o cabeçalho
  de origem.

### C2. Expressive Keyboard (ID 42) — tema alternativo completo
- Upstream: patch `features/expressivekeyboard/` (22 LOC, só marcador + SoftKey
  `EXPRESSIVE_KEYBOARD`, afterOrder 550, `EXPRESSIVE_KEYBOARD_RUNTIME_AFTER_SOFT_KEY_BOUND`);
  runtime `extension/.../extension/expressive/` (~7,4k LOC: estilos, AGSL, sons, shaders,
  mods QuickJS). Depende de `gboardFrostedGlassLifecyclePatch` (existe na Community).
- Dividir em 3 commits: (a) runtime + enum SoftKey + toggle, só formas/cores; (b) sons e
  efeitos de toque; (c) mods QuickJS (a Community tem `extension/quickjs`: reutilizar).
- Regra do plano mestre: é um tema **alternativo**; não excluir nem sobrepor Frosted Glass.
  Teste: com Expressive desligado, o render dos SoftKeys fica idêntico (sem hook ativo).

### C3. Theme Builder (ID 52)
- Upstream: `src/main/kotlin/dev/custom/gboardpatches/patches/extras/GboardThemeStudioPatch.kt`
  (104 LOC); runtime `src/main/java/dev/custom/gboardpatches/ui/KeyboardThemeRuntime.java`,
  `KeyboardThemeStudioActivity.java` (1,6k), `ColorWheelDialog.java`, `KeySkin.java`.
- **Bloqueio de política**: o upstream usa `extendWith("extensions/colorwheel.dex")`, um binário.
  Portar só a partir da fonte Java (`ColorWheelDialog.java` está no repo).
- Hook upstream: `SoftKeyView.A(SoftKeyDef)V` → `applyKey(View, Object)`. Na Community, usar
  uma entrada SoftKey (afterRuntimeCalls), não o hook direto.
- Atividade: registrar no manifesto via o padrão Community (ver como
  `GboardTilePreferencesActivity` é declarada).

### C4. Glass Press Effect (ID 54)
- Upstream: `features/immersive/GboardGlassPatches.kt` → classe
  `Lapp/immersivekeyboard/extension/PressEffect;`, que **só existe no binário**
  `src/main/extensions/immersive-keyboard.mpe` (GPLv3, JacksonJones2003/immersive-keyboard-patches).
- Bloqueado pela regra "sem binários". Opções para o usuário decidir: (a) obter a fonte no
  repositório original (host github.com) e portar; (b) reimplementar o efeito (bloom + dip das
  teclas vizinhas) em `extension/glasspress/`, com hook de toque no `InputView.dispatchTouchEvent`
  (fingerprint `InputViewDispatchTouchFingerprint` do upstream). **Não iniciar sem decisão.**
- Deve ser um efeito independente e selecionável (plano mestre).

### C5. Keyboard Icon Packs (ID 65)
- Upstream: `dev/custom/gboardpatches/patches/extras/KeyboardIconPackPatch.kt` (74 LOC),
  `ui/KeyboardIconPackRuntime.java`. Depende do Theme Builder no upstream; na Community deve ser
  **independente** do tema (plano mestre): mover a dependência compartilhada (render de ícone)
  para uma entrada SoftKey própria, sem exigir C3.
- Mesmo bloqueio do `colorwheel.dex` → usar a fonte.

### C6. Material 3 Expressive Look (ID 70)
- Upstream: `features/expressivelook/GboardExpressiveLookPatch.kt` (197 LOC; alvos `Lqgi;`,
  `Lrfo;->t`; conferir no smali) + `extension/expressivelook/` (394 LOC).
- Tema alternativo: mutuamente compatível com C2 (definir precedência: se os dois estiverem
  ligados, C2 vence nos SoftKeys e C6 só na moldura; documentar no toggle).

### C7. Smooth Suggestion Animations (ID 101) e C8. Toolbar Round Chips (ID 119)
- Compartilham a infra: `features/toolbarroundchips/` (130 LOC; alvos `Laajh;`, `Laalq;`) e
  `extension/toolbarroundchips/` (~2k LOC); SoftKey `TOOLBAR_ROUND_CHIPS` (afterOrder 910,
  `TOOLBAR_ROUND_CHIPS_RUNTIME_AFTER_SOFT_KEY_BIND`). Smooth depende de
  `gboardSmoothSuggestionsFeatureMarkerPatch` + o SoftKey de chips.
- Ordem: C8 primeiro (infra + chips); C7 depois, só animações (6 estilos).
- Risco: a Community já ajustou a aparência dos chips de sugestão (#47, "suggestion-chip
  appearance"). Teste visual obrigatório com Frosted Glass e AMOLED.

### C9. Estilo iOS (ID 132)
- Upstream: `features/ioslayout/GboardIosQwertyLayoutPatch.kt` (resource patch, troca XML de
  layout) — 524 LOC no diretório, que também contém o flick japonês (**excluído**: ID 133).
- Restrição do plano mestre: "geometria, feedback e integração com correção nativa, **sem
  remapeamento**". Portar só a geometria/posição do globo e as páginas de símbolos;
  não alterar o mapeamento de teclas. Depende do refresh de cache das definições de teclado
  (ver o comentário no `GboardPatchRegistry.kt` do upstream, perto de `iOS QWERTY layout`).
- Conferir a convivência com English QWERTY Flick Case (aprovado).

### C10. Conferência do Flick Case (ID 40) no código atual
O commit `514ca7a` (bloco 03) adicionou "deslizar para baixo força minúscula" ao pointer patch.
O plano mestre diz para não exigir flick para baixo. Ação: (1) teste unitário confirmando que o
flick para cima continua chamando `jasondevToggleAsciiCase`; (2) colocar o slide-down atrás de um
toggle desligado por padrão, ou revertê-lo. Perguntar ao usuário antes de escolher.

## Fase D — bloco 05 (somente após aprovação explícita)

O plano mestre exige especificação aprovada antes da execução. Para cada item, o Sonnet deve
**primeiro** escrever uma especificação curta (comportamento, UI, privacidade, testes) e pedir
aprovação.

- **D1. Crash reporter Community (ID 20)** — upstream `features/crashreporter/GboardCrashReporterPatch.kt`
  (`callAtAppStart` → `extension/diagnostic/CrashRecorder.java`). Diferença exigida: **não
  copiar automaticamente** para o clipboard. Gravar local (arquivo em `noBackupFilesDir`, limite
  de tamanho) e exibir/compartilhar sob ação explícita em Configurações.
- **D2. Hidden Flags Override (ID 57)** — upstream
  `extension/extensions/rambler-enhancements/.../RamblerHiddenFlagOverrideRuntime.java` (180 LOC).
  Flags upstream: `agentic_dictation_emoji_skintone_replacement`,
  `agentic_dictation_persist_ui_on_keyboard_switch`, `enable_email_provider_completion`,
  `enable_jetson_in_toolbar`, `enable_system_clipboard_direct_paste_for_quick_paste`,
  e mais três que a Community **já** força em `RamblerEnhancementsSettings.override()`.
  Consolidar tudo num único ponto (o `override()`/`GboardFlagFamilyComposer` existente),
  removendo duplicidade com B6. Não criar um segundo store de override.
- **D3. Patch Conflict & Synergy Advisor (ID 74)** — upstream `features/advisor/` (marcador +
  página) + `extension/advisor/` (1,3k LOC). Diagnóstico só de leitura (marcadores de feature e
  preferências). Adaptar as regras de conflito à lista de features da Community (não às do upstream).

## Fase E — backlog final

- **E1.** Regressão do redimensionamento do teclado (altura): reproduzir e bisectar entre
  `main` e o HEAD da consolidação antes de qualquer mudança.
- **E2.** Per-app Profiles (ID 75): upstream `dev/custom/gboardpatches/patches/keyboard/AppProfilePatch.kt`
  (312 LOC, alvo `Lesj;`). Só depois de E1. Reutilizar `RamblerEditorSession` (identidade do
  app) em vez de criar outro rastreador de editor.
- **E3.** Rota de áudio / seleção de microfone / captura silenciosa / fallback para o mic interno:
  integrar com A2 (os mesmos contadores), sem um segundo gravador.

## 4. Checklist por tarefa (copiar no PR)

- [ ] Item e ID do catálogo citados; nada fora do catálogo
- [ ] Alvos obfuscados conferidos no smali 176125038
- [ ] ABI via `RuntimeCallId`; sem `invoke-static` cru
- [ ] Toggle desligado por padrão, PT-BR, backup coberto
- [ ] `javac` local OK; teste unitário escrito; CI verde
- [ ] Logs só com metadados
- [ ] Comportamentos aprovados intactos (At-Mention, Flick para cima)
- [ ] "Não implementado e por quê" no commit/PR
- [ ] Roteiro de teste físico para o usuário, com o SHA do build (A1)
