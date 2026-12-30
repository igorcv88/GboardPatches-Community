# Plano de execução — porting GLYPHCHEMY → Community (Gboard 18.8.3)

> **Revisão Pós-Build 173 (`docs/HANDOFF_CARBON_POST173.md` — prevalece sobre decisões anteriores):**
> - **P0-A (Rambler):** recuperação headless de áudio via `RamblerRecoveryRuntime` com extração síncrona antes de `Lslz.c()`, spill acima de `16 MB` em `noBackupFilesDir/rambler_recovery_tmp`, continuidade estrita de `InputConnection` viva + `startInputSeq`, cancelamento explícito pelo `X` (`-10066`), e cobertura do ramo `:cond_37` (`commitTextWithDiff`). `deactivation_delay_ms` mantido em `250 ms` (sem gravação em background).
> - **P0-B (Writing Tools):** rota nativa (`Loso.e`/`Loso.f`) isolada, remoção do estado global `traceStyle`, promoção `"v3" -> "v10"` em `writing_tools_v2_fallback_prompt_template_version` quando `use_mdd == false`, e reset de `Lhzh.f` em chips personalizados e em respostas com `0` drafts (eliminando acúmulo `+237` chars).
> - **P1-B (Simplificação & Configurações):** `Expressive Keyboard`, `Material 3 Expressive Look` e `iOS Style` arquivados em `archive/pr51-experimental-styles-202612` (`6057720`) e removidos do bundle de produção com `StyleDeprecationMigrator`. Configurações reorganizadas em **5 seções nativas** (`Voz e inteligência artificial`, `Digitação e produtividade`, `Aparência`, `Feedback`, `Avançado`).
> - **P1-A (Frosted Glass):** efeito de superfície independente de tema com `FrostedGlassSheetDrawable` contínuo, iluminação especular direcional de borda, teclas discretamente gravadas e suporte opcional seguro a curva de cor `SemBlurInfo` na One UI (sem refração simulada e sem loop contínuo).

Data: 21/12/2026 (rev. 2, com as decisões do usuário de 21/12). Implementador: Sonnet, em
**rodadas cumulativas** (§3). Este documento é a versão executável do *Plano mestre atualizado*
(catálogo de seis blocos). **Escopo = catálogo do plano mestre, completo.** Itens marcados
"Excluído" no plano mestre não aparecem aqui.

**Precedência:** instrução direta do usuário > este plano > plano mestre/handoffs > upstream.

## Status da R1 (atualizado em 21/12, build desta branch)

| Item | Código | CI/apply | Físico |
|---|---|---|---|
| A3 identidade/inserção | feito (`8d4a5a5`) | — | **aprovado nos cenários testados** (Termux→ChatGPT, consecutivos, cancelar, troca de app, histórico) |
| A1 identidade do build | `0.0.0-review.<run>.g<sha7>` no nome do MPP, Sobre → Patch Version e log `GboardPatchesBuild` | pendente | pendente |
| A2 recuperação de ditado | **Fase 0 apenas** (diagnóstico sem PCM/texto); Fases 1–3 aguardam coleta (ver `P0_RAMBLER_RECOVERY_PLAN.md`) | pendente | **aberto** (novo descarte após A3 sem coleta) |
| A4 Writing Tools | só `WritingToolsTrace` (sem correção) | pendente | **não aprovado** |
| A6 aviso aos 600 s | feito com `Handler` na main, ligado aos hooks de ciclo de vida (não usa `Lkrx`/`Lkrw`); 1×/geração; só se máx. > 600 s | verde | pendente |
| B1 Clean Links | rota da pill (`Lfqx.g`→`Lftd.d`) limpa no dispatcher, journal Undo/Redo, long-press copia link completo; `adurl` duplamente codificado | verde | pendente (URL `/aclk` do usuário) |
| B2–B6 (R2) | B2 backup lógico + merge; B3 página CRUD + backup; B4 nativo; B6 toggles expostos | verde | pendente |
| C0, C6, C2 (R3) | C0 seletor único de estilo; C6 Material 3 Expressive Look; C2 Expressive Keyboard (estilos, formas, sons/haptics, shaders, mods QuickJS) | verde | pendente |
| C4, C3, C5, C1 (R4) | C4 Glass Press Effect; C3 Theme Builder da fonte (sem `colorwheel.dex`, backup); C5 Icon Packs independente; C1 Custom Hold Popups (SoftKey composer + hooks dinâmicos) | em validação CI | pendente |
| C8, C7, C9 (R5) | C8 Toolbar Round Chips; C7 Smooth Suggestions (6 estilos); C9 Estilo iOS (via C0, geometria + feedback visual + espaço nativo preservado) | em validação CI | pendente |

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

- Um item do catálogo por commit (mensagem com o ID e o que **não** foi feito), vários
  commits por rodada, **uma** CI no fim da rodada (§3). Não abrir sessão nova por tarefa pequena.
- Nunca mudar comportamento aprovado fisicamente: At-Mention (aprender/sugerir), Flick Case
  **para cima** = inverte a capitalização atual. Não exigir flick para baixo.
- Nada de texto do usuário em logs (só metadados: pacote, IDs, contadores, estados).
- **Defaults:** preservar o default já aprovado para cada recurso (handoffs 00–04 / decisões
  do usuário). Só um recurso novo sem decisão registrada nasce desligado. Toggle em
  Configurações Community, chave coberta pelo backup (`GboardPatchesBackupManager`); falha de
  binding = feature inativa + `println` de aviso no patch, nunca crash.
- Portar **fontes**, nunca binários pré-compilados (`.mpe`, `.dex` prontos). Para C3/C4/C5 as
  fontes existem (ver cada item); reimplementar só o que realmente faltar.
- Temas/estilos de teclado são **alternativas selecionáveis**, nunca composição híbrida (§C0).
  Efeitos de toque e icon packs são independentes do estilo quando compatíveis.
- Não fazer merge, release ou tag. Não fechar/reabrir PR para disparar CI.
- Em cada commit: §2.6 nos arquivos alterados. No fim da rodada: push, CI do PR #51; se
  falhar, corrigir antes da próxima rodada.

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

## 3. Rodadas (cada uma = vários commits + uma CI no fim)

| Rodada | Conteúdo | Pré-condição |
|---|---|---|
| R1 — P0 + identidade | A1, A2 (instrumentação), A4 (instrumentação), A6, B1 | nenhuma |
| R2 — fechamento 01/02 | B2, B3, B4, B6 | R1 com CI verde |
| R3 — estilos (infra) | C0, C2, C6 | R1 |
| R4 — tema/ícones/efeitos | C3, C5, C4, C1 | R3 |
| R5 — iOS + chips | C9, C8, C7 | R3 |
| R6 — bloco 05 | D1–D3 | 00–04 estáveis + aprovação do usuário |
| R7 — backlog | E1–E3 | liberação explícita |

Entre rodadas: entregar ao usuário o MPP da CI e um roteiro de teste físico curto, com o SHA
(A1). Correções baseadas em coleta física (A2/A4 fase 2, A3) entram na rodada seguinte à coleta.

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

### A6. Rambler — aviso informativo aos 600 s (especificação definitiva do usuário, 21/12)
**Requisito:** quando a duração máxima configurada do Rambler for **> 600 s**, mostrar um aviso
informativo ao completar 600 s de ditado. O aviso não interrompe o reconhecimento, não cancela a
sessão e não inicia contagem regressiva. O aviso nativo de aproximação do limite real continua
separado e intacto. Duração máxima e Auto Stop por silêncio continuam independentes; **não**
impor limite de 10 min. 600 s é requisito nosso (não existe constante nativa).

**Mecanismo nativo (smali 176125038, confirmado):**
- `Lndf;->ag` = `jetson_max_session_duration_seconds` (padrão 300 = `0x12c`);
  `Lndf;->ah` = `jetson_timeout_warning_seconds` (padrão 20).
- `Lkrw;->g()V` ("onStartSuccess", `smali_classes2/krw.smali:618`): `delay = ag - ah`; se `> 0`,
  agenda `Leqf(krx, ah, 4)` em `Lkrx;->c:Lycf` via `Lycf;->a(Runnable,J,TimeUnit)` e guarda o
  future em `Lkrx;->n:Lycd` (linha 767). O callback chega em `Lfiu;->fZ(Duration)`
  (onTimeoutApproaching, toast nativo).
- Cancelamento nativo: `Lkrx;->e()V` (cancela `n`), chamado em `krx.f()` (pause), `krx.q(Lsna;)`
  (stopListeningVoice), `krx.s(Lsna;)` e no início de `krw.g()`.
- Atenção: `Lkrw;` já é patchada pelo Auto Stop (`GboardRamblerAutoStopPatch.kt`,
  `RAMBLER_AUTO_STOP_CALLBACK = "Lkrw;"`): inserir o hook novo sem quebrar o helper existente.

**Implementação:**
1. Runtime novo `rambler/RamblerDurationNotice.java`:
   `onTimersArmed(Object krx)` e `onTimersCancelled(Object krx)`.
2. Hook na saída de `Lkrw;->g()V` (depois do `iput ... Lkrx;->n`): passar `iget-object Lkrw;->a`
   (o `krx`). O runtime só age se houver sessão Rambler ativa
   (`RamblerTextPipeline`, geração corrente) e `ag` efetivo `> 600` (ler pelo mesmo
   override de `RamblerEnhancementsSettings`; sem override = padrão nativo 300 → nada a fazer).
   Delay = `600 s − (agora − início da geração)`; se `≤ 0` ou se já foi mostrado nesta geração,
   não agenda. Agenda **no mesmo scheduler** `Lkrx;->c:Lycf` (reflexão no método
   `a(Runnable,long,TimeUnit)` da interface) e guarda o future num campo do runtime.
3. Hook na saída de `Lkrx;->e()V` → `onTimersCancelled`: cancela o future pendente. Também
   cancelar em `RamblerTextPipeline.cancel()` (aborto) e no fim de sessão.
4. O runnable posta na main thread um `Toast` PT-BR curto, uma vez por geração:
   "Ditado em andamento há 10 minutos. A gravação continua." Sem polling, sem serviço, sem
   gravador. Retry nativo (que rearma `krw.g`) não duplica o aviso (marca por geração).
5. Testes: duração nativa (300) → nunca agenda; 15 min → agenda em 600 s; cancelamento em stop
   e abort; retry não duplica; aviso nativo de `fZ` segue disparando em `max − ah`.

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

### B4. Voice Corrections (ID 86) — import/export **nativo**
O Gboard 18.8.3 já tem import/export da lista de correções atrás da flag
`enable_rambler_voice_correction_list_import_export` (`smali/ndf.smali:515`). A Community já
declara a constante (`GboardRamblerStockPolicy.ENABLE_VOICE_CORRECTION_LIST_IMPORT_EXPORT_FLAG`,
linha 29) e a inclui na lista de flags da linha ~63.
1. Confirmar no smali quais telas/ações a flag habilita e se o valor forçado chega à UI nativa
   de correções (testar a leitura com a flag em `GboardRamblerStockPolicy`).
2. Se faltar só a flag ou a entrada de menu, corrigir isso. **Não** criar outro sistema de
   import/export. Validar o limite de 500 e a deduplicação na rota nativa.

### B5. Remove Translate Limit (ID 92)
Só teste físico (> 200 caracteres) após A1. Nenhum código.

### B6. Hidden flags nativas do 01/81 (Toolbar & Revert Extras)
`RamblerEnhancementsSettings.override()` já força `agentic_dictation_enable_auto_parallel_retry`,
`enable_rambler_al_toolbar_overflow_menu` e `rambler_preserve_rewritten_text_on_revert`. Conferir
na UI se os três estão expostos e funcionam.
**Direct Quick Paste** (`enable_system_clipboard_direct_paste_for_quick_paste`): **não ativar
indiscriminadamente** — essa rota pode contornar o Clean Links. Requisitos:
1. Mapear no smali o caminho da colagem rápida com a flag ligada e verificar se passa pelo hook
   do cleaner (`features/cleanlinks/GboardCleanLinksPastePatch.kt`).
2. Texto comum: comportamento nativo intacto. URLs elegíveis: sempre colar a versão limpa.
3. Se a rota direta ignorar o cleaner, ou se hooka a rota direta com o mesmo cleaner, ou se a
   flag fica desligada. Teste unitário para as duas rotas.

## Fase C — itens pendentes 03–04

Para cada item: upstream @ `bd812fc` (conferir o mesmo arquivo no HEAD 1.5.11 e preferir a
versão mais nova só se ela corrigir algo da 18.8.3).

### C0. Seletor de estilo do teclado (infra, primeiro da R3)
Expressive Keyboard (C2), Material 3 Expressive (C6), Frosted Glass (existente), iOS (C9) e os
temas personalizados (Custom Theme existente, Theme Builder C3) são **alternativas
selecionáveis**: um único seletor "Estilo do teclado" (`Nativo` + cada estilo), uma chave de
preferência, coberta pelo backup. Cada runtime de estilo consulta essa chave e só atua quando
selecionado. **Proibido** combinar estilos (um controlando teclas e outro a moldura).
- Frosted Glass e Custom Theme já existem com toggles próprios: migrar para o seletor
  preservando o valor atual do usuário (se Frosted estava ligado → seletor = Frosted).
  Teste de migração.
- Independentes do seletor (quando compatíveis com o estilo ativo): efeitos de toque (C4,
  Key press effects) e Icon Packs (C5). Se um estilo for incompatível com um efeito, o efeito
  fica desabilitado na UI com explicação, não removido.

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
- É uma alternativa do seletor C0; não excluir nem sobrepor Frosted Glass.
  Teste: com outro estilo selecionado, o render dos SoftKeys fica idêntico (hook inativo).

### C3. Theme Builder (ID 52)
- Fontes (portar integralmente, licença e cabeçalhos preservados):
  `src/main/kotlin/dev/custom/gboardpatches/patches/extras/GboardThemeStudioPatch.kt` (104 LOC) e
  `src/main/java/dev/custom/gboardpatches/ui/` → `KeyboardThemeRuntime.java`,
  `KeyboardThemeStudioActivity.java` (1,6k), `ColorWheelDialog.java`, `KeySkin.java`.
- O upstream carrega `extensions/colorwheel.dex` via `extendWith`. **Não** usar o binário:
  compilar `ColorWheelDialog.java` da fonte no módulo `extensions/extension`. Antes, listar as
  classes que existem dentro do `.dex` (`dexdump`/`baksmali` em `/tmp`) e conferir que todas têm
  fonte; reimplementar só o que faltar.
- Hook upstream: `SoftKeyView.A(SoftKeyDef)V` → `applyKey(View, Object)`. Na Community, usar
  uma entrada SoftKey (afterRuntimeCalls), não o hook direto. Atua só quando o seletor C0 está
  em "Tema personalizado/Theme Builder".
- Atividade: registrar no manifesto via o padrão Community (ver como
  `GboardTilePreferencesActivity` é declarada).

### C4. Glass Press Effect (ID 54)
- Fonte original (GPLv3): `JacksonJones2003/immersive-keyboard-patches`,
  `extensions/extension/src/main/java/app/immersivekeyboard/extension/PressEffect.java`
  (294 LOC, só APIs Android: `onTouch(View, MotionEvent)` e `draw(View, Canvas)`). Patch de
  referência: `patches/src/main/kotlin/app/immersivekeyboard/patches/gboard/GlassPressEffectPatch.kt`
  (+ `Fingerprints.kt`: `InputView.dispatchTouchEvent(MotionEvent)Z` na entrada e
  `dispatchDraw` logo após a chamada ao super).
- Destino: `extension/glasspress/PressEffect.java` (pacote Community, cabeçalho GPLv3 e origem).
- **Conflito a tratar:** a Community já hooka `InputView.dispatchTouchEvent`
  (`features/shiftdelete/GboardShiftDeleteBytecodePatch.kt`). O efeito é só observador: inserir a
  chamada na entrada, sem consumir o evento, e garantir que a ordem com o ShiftDelete não muda o
  comportamento dele (teste de contrato com os dois patches).
- Efeito independente e selecionável (toggle próprio), compatível com qualquer estilo C0 que
  não desenhe por cima do `dispatchDraw`.

### C5. Keyboard Icon Packs (ID 65)
- Fontes: `dev/custom/gboardpatches/patches/extras/KeyboardIconPackPatch.kt` (74 LOC),
  `ui/KeyboardIconPackRuntime.java`. Mesmo tratamento do `colorwheel.dex` de C3.
- Independente do estilo C0: o upstream depende do Theme Builder; separar o render de ícone em
  entrada SoftKey própria, sem exigir C3. Teste: icon pack ativo com estilo Nativo e com
  Frosted.

### C6. Material 3 Expressive Look (ID 70)
- Upstream: `features/expressivelook/GboardExpressiveLookPatch.kt` (197 LOC; alvos `Lqgi;`,
  `Lrfo;->t`; conferir no smali) + `extension/expressivelook/` (394 LOC).
- Alternativa do seletor C0 (exclusiva com C2, Frosted, iOS e temas personalizados).

### C7. Smooth Suggestion Animations (ID 101) e C8. Toolbar Round Chips (ID 119)
- Compartilham a infra: `features/toolbarroundchips/` (130 LOC; alvos `Laajh;`, `Laalq;`) e
  `extension/toolbarroundchips/` (~2k LOC); SoftKey `TOOLBAR_ROUND_CHIPS` (afterOrder 910,
  `TOOLBAR_ROUND_CHIPS_RUNTIME_AFTER_SOFT_KEY_BIND`). Smooth depende de
  `gboardSmoothSuggestionsFeatureMarkerPatch` + o SoftKey de chips.
- Ordem: C8 primeiro (infra + chips); C7 depois, só animações (6 estilos).
- Risco: a Community já ajustou a aparência dos chips de sugestão (#47, "suggestion-chip
  appearance"). Teste visual obrigatório com Frosted Glass e AMOLED.

### C9. Estilo iOS (ID 132) — escopo completo
Alternativa do seletor C0. **Não** se reduz a troca de XML. Inclui:
1. **Proporções e espaçamento** das teclas e das fileiras; **altura do corpo alfabético**;
   posição do globo e páginas de símbolos "123"/"#+=". Fonte de geometria:
   `features/ioslayout/GboardIosQwertyLayoutPatch.kt` (resource patch; ignorar a parte do flick
   japonês, ID 133 excluído). Depende do refresh de cache das definições de teclado (comentário
   perto de `iOS QWERTY layout` no `GboardPatchRegistry.kt` do upstream).
2. **Feedback visual** de toque no estilo iOS (popup/realce da tecla), via entrada SoftKey e o
   mesmo ponto de toque de C4 (observador, sem consumir eventos).
3. **Integração com a correção nativa de toque**: as áreas de toque precisam acompanhar a nova
   geometria para o modelo espacial do Gboard continuar correto. Verificar no smali onde o
   Gboard calcula os limites de tecla para o decodificador e garantir que vêm do layout
   (não de constantes). Teste de regressão: taxa de autocorreção igual em texto controlado.
4. Preservar **mapeamento e funções existentes** (sem remapear teclas; Flick Case para cima,
   long-press, Shift+Backspace, cursor trackpad, top row intactos).

### C10. Flick Case (ID 40) — **concluído** (`8411bac`)
Revertido o slide-down: patches e teste restaurados ao estado aprovado (= `main`). Flick para
cima inverte a capitalização; slide-down nativo intocado. Sem toggle novo.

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
- [ ] Default aprovado preservado (novo sem decisão = desligado), PT-BR, backup coberto
- [ ] Estilos só via seletor C0; efeitos/ícones independentes
- [ ] `javac` local OK por commit; teste unitário escrito; CI verde no fim da rodada
- [ ] Logs só com metadados
- [ ] Comportamentos aprovados intactos (At-Mention, Flick para cima, sem slide-down)
- [ ] "Não implementado e por quê" no commit/PR
- [ ] Roteiro de teste físico para o usuário, com o SHA do build (A1)
