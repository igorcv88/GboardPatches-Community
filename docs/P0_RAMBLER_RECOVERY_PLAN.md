# P0 — Recuperação de ditados do Rambler (plano executável)

Data: 21/12/2026. APK alvo: Gboard `18.8.3.1022711984-release-arm64-v8a`, versionCode 176125038.
Smali de referência: `assc0d3r/glyphchemy` → `rea-1883-release-smali/` (mesmo versionCode).
Complementa `docs/P0_RAMBLER_RECOVERY_FINDINGS.md` (achados estáticos anteriores) e substitui o
item A2 de `docs/PORTING_PLAN_GLYPHCHEMY_1883.md`. Nomes ofuscados valem só para esta versão.

**Objetivo:** nenhuma fala capturada pode ser perdida em silêncio por uma falha recuperável.
**Invariantes (não negociáveis):**
- Manter a correção de identidade do editor (`RamblerEditorSession`, `8d4a5a5`), já aprovada
  fisicamente. Nunca inserir automaticamente em app/campo diferente do que originou o ditado.
- Não fabricar `onStartOfSpeech`. Não desligar cancelamentos de forma indiscriminada.
- Não iniciar segundo gravador. PCM e texto nunca em log nem em disco. Instrumentação =
  metadados, estados e contadores.
- Cancelamento deliberado do usuário continua descartando (comportamento esperado).

Legenda: **[C]** confirmado no smali · **[H]** hipótese · **[D]** depende de diagnóstico físico.

---

## 1. Arquitetura nativa identificada

| Papel | Classe (18.8.3) | Observação |
|---|---|---|
| AgenticDictationExtension | `Lfiu;` (`smali/fiu.smali`) | orquestra sessão, UI, erros, retry |
| RamblerUiManager | `Lfmf;` (abstrata) / `Lflt;` + `Lfmw;` | estados `Lfmg;` |
| Estados de UI | `Lfmg;` | `a` IDLING, `b` WAITING, `c` LISTENING, `d` PROCESSING, `e` RETRYING, `f` POST_SESSION_NOTICE, `g` ERROR |
| Ação de erro | `Lflr;` | `a` NONE, `b` RETRY, `c` NEW_SESSION, `d` RETRY_CHIP |
| Tipo de retry | `Lfib;` | `a` SERVER, `b` ON_DEVICE, `c` AUTO_PARALLEL, `d` USER_PARALLEL |
| Estado de fallback | `Lkts;` (`fiu.f`) | `a` NONE, `b` SERVER_QUOTA_EXCEEDED, `c` SERVER_RETRY_LIMIT_REACHED, `d` SERVER_UNAVAILABLE, … PARALLEL_RETRY_WITH_ON_DEVICE |
| Motivos de parada/erro | `Lsna;` | `b` TIMEOUT, `c` USER_TERMINATED, `g` RECOGNITION_AUDIO_ERROR, `h` AUDIO_FOCUS_FAILURE, `l` ONLY_ZEROS, `m` SYSTEM_SILENCED, `q` ABORT_COMPOSING, `w` UI_CLOSED, `C` SHUTDOWN_AGENTIC_EXTENSION_ON_DEACTIVATE, `Q` STOP_LISTENING, `T` EMPTY_RESULT, `U` SAFETY_BLOCKAGE, `V` SERVER_QUOTA_DRAINED |
| Motivo de stop para o handler | `Lsmj;` | `a` SELECTION_CHANGE, `b` KEYBOARD_CHANGE, `c` ABORT_COMPOSING, … `MIC_TAP` |
| Wrapper do handler de voz | `Lfjh;` (`fiu.g`) | `f(Lsme;)[B` = getCachedData; `e()Z` = sessão ativa; `a()Lktg;` = tipo de reconhecedor |
| VoiceInputManager | `Lkrx;` / callback `Lkrw;` | timers de sessão (`n` = aviso de limite), speech level, onStartSuccess `krw.g()` |
| Reconhecedores | `Lkun;` NewS3, `Lfkk;` JetsonLite, `Lktb;` Soda (on-device), `Lkqk;` ParallelBatch | `Lktg;`: AIAI, FALLBACK_ON_DEVICE, JETSON_LITE (`c`), NEW_S3, NGA_DICTATION, ON_DEVICE |
| **AudioCache** | `Lslz;` (`com/google/android/libraries/inputmethod/voice/AudioCache`) | 2 `ByteArrayOutputStream`: `b` (codificado, DEFAULT) e `c` (PCM, só se `enable_pcm_audio_caching_for_offline_fallback`) |
| Plano de retry com áudio | `Lfit;` (`AgenticDictationExtension$ParallelRetryPlan`) | `a(Lfjh;Lflt;)V` reenvia bytes em cache: log "Retrying parallel batch recognition: retryType=%s, s3AudioLength=%d, liteAudioLength=%d" |
| Seleção de microfone | `Ltla;` AudioFocusHandler | ignora Bluetooth de carro no scan inicial; prioriza fio/USB |

### 1.1 Ciclo de vida (métodos de `Lfiu;`)
- `f(Lzhb;)V` onVoiceStart · `fW()V` onListeningStop · `fX()V` onVoiceStop · `d(Lsna;)V`
  onVoiceError · `E(Lflr;Z)Z` onErrorAction · `j(Labhx;Lsmg;String)V` onVoiceText ·
  `y()V` abortVoiceSession · `z(Z)V` encerramento por desativação · `hp()V` onDeactivate ·
  `fH(...)Z` onActivate · `k(EditorInfo,Z)V` onUpdateEditorInfo · `m(Lojj;)Z` handleKeyEvent ·
  `fZ(Duration)V` onTimeoutApproaching · `v(ZLfib;)Lfis;` monta plano de retry ·
  `O(Z)[B` lê cache (`true` = lite/PCM, `false` = S3) · `C()Z` inicia nova sessão ·
  `D()Z` reconhecedor == JETSON_LITE · `N()Z` lista de transcrições `fiu.l` não vazia.

### 1.2 AudioCache — existência, capacidade, duração e descarte **[C]**
- Escrita: `Lslz;->a()/b()` devolvem os streams; gravados por `kun.o(...)` (startRecognition do
  NewS3, `kun.smali:3023/3031`) e `fkg.run` (`fkg.smali:1157/1165`).
- **Reset (descarte)**: `Lslz;->d(Z)V` recria os streams no `startRecognition` (`kun.smali:2805`,
  `fkk.smali:1442`) → o cache **sobrevive até a próxima sessão de reconhecimento**.
- **Clear**: `Lslz;->c()V` em `kun.o` (2939), `fkk.g()` shutdown (925), `fkg.run` (1133),
  `ffl` caso default (Runnable diferido).
- **Capacidade**: `ByteArrayOutputStream` **sem limite** → cobre o ditado inteiro. Memória
  estimada **[H]**: PCM 16 kHz/16 bit mono ≈ 32 KB/s (≈ 19 MB em 10 min).
- `abortVoiceSession` (`fiu.y`) **não** limpa o cache **[C]**. Se a desativação (`fiu.z` →
  `Leqe(fjh, SHUTDOWN_AGENTIC_EXTENSION_ON_DEACTIVATE)`) leva ao shutdown que chama `slz.c()`
  é **[D]** (medir tamanho do cache antes/depois na Fase 0).

### 1.3 Retry e fallback nativos **[C]**
- `fiu.d(Lsna;)` (onVoiceError) escolhe a ação (log "onVoiceError: action=%s", linha 8742):
  - `U`, `g`, `h`, `m` → NEW_SESSION (sem reaproveitar áudio).
  - `T` EMPTY_RESULT: se `D()` (lite) ou `fiu.f != NONE` → NEW_SESSION; se `N()` (já há
    transcrição) → NEW_SESSION; senão → RETRY.
  - Demais: com `agentic_dictation_enable_auto_parallel_retry` (`Lndf;->P`) →
    `v(true, USER_PARALLEL)` não nulo ⇒ RETRY_CHIP, senão RETRY/NONE.
  - Se P e ação == RETRY: "Pending auto-retry on voice error" → `fiu.R = true`; o retry roda em
    `fX()` ("Auto-retrying session on voice stop", 10158) via `E(RETRY, true)` →
    `v(P, AUTO_PARALLEL)` → `Lfit;->a(fjh, flt)` com os bytes de `O(false)`/`O(true)`.
  - `E(...)` loga "No audio cached to retry." (7368) quando o cache está vazio.
- A Community já força P, `enable_pcm_audio_caching_for_offline_fallback` e
  `jetson_defer_error_propagation_on_network_failure` (`RamblerEnhancementsSettings.override`,
  chave "retry", padrão ligado). Os dois últimos já vêm `true` no APK.
- Fallback on-device: `v(false, …)` usa `jetson_no_network_fallback_strategy` (`Lndf;->M`,
  `ndf.a()` = `M == 3`) e `agentic_dictation_max_server_retries` (`Lndf;->f`, padrão -1).
  `fallbackAvailable=false` no log vem de `Lktr;` (parâmetros de sessão) — **[H]**: ausência de
  pacote offline pt-BR; **[D]**.
- Conclusão: **o reenvio do áudio já capturado ao reconhecedor existe nativamente**
  (`Lfit`). O trabalho é levar os caminhos de perda até ele.

---

## 2. Causas e mecanismos de perda de ditado

| # | Caminho | Mecanismo | Evidência |
|---|---|---|---|
| L1 | OK sem start-of-speech | `fW()` com estado WAITING e `agentic_dictation_ignore_start_of_speech` (`Lndf;->L`) = false → não prepara commit; `RamblerUiManager.handleIdlingState` (`feu.smali` `:pswitch_15`, ~1878) roda `Lfmf;->c` = `Lffl(fiu, 0xe)` → `fiu.y()` | log 02:36:58 **[C]** |
| L2 | Teclado fecha / troca de teclado | `fiu.hp()` → `z()` imediato (`agentic_dictation_deactivation_delay_ms` = 0) → `y()` sempre; toast "interrompido" só se `…show_interrupt_error_message_upon_deactivation` | **[C]** |
| L3 | Editor recarrega / seleção muda | evento `-0x2752` (`VoiceImeUtils.c`, ABORT_COMPOSING) → `fiu.m(Lojj)` → `y()` | log 02:37:03.957 **[C]** |
| L4 | Troca de modo de entrada para STT | `Lfip;->a` (`msa == STT`) → `y()` | **[C]** |
| L5 | Resultado chega com extensão inativa | `fiu.j` testa `ai()`; se falso "Extension is not activated, skipping onVoiceText" (11423) e descarta | **[C]** |
| L6 | Resultado chega depois do aborto (extensão ativa) | final S3 04.493 sem `onVoiceText` | onde é descartado: **[D]** |
| L7 | EMPTY_RESULT com transcrição parcial existente | ação NEW_SESSION → áudio em cache não é reaproveitado | **[C]** |
| L8 | Erro de áudio/foco (`g`,`h`,`m`) | NEW_SESSION | **[C]** |
| L9 | Captura silenciosa (rota errada, BT, carro) | Rambler não tem detecção de silêncio total (ONLY_ZEROS só é emitido por `Liqf;`, caminho NGA) | **[C]** ausência; causa física **[D]** |
| L10 | Commit rejeitado pela guarda de editor | já tratado: histórico + toast (`8d4a5a5`) | **[C]** |

---

## 3. Pontos exatos de intervenção

### 3.1 APK (todos via `RuntimeCallEmitter` + `RuntimeCallId`, try/catch, falha = no-op)

| ID | Alvo | Ponto | Chamada (proposta) |
|---|---|---|---|
| H1 | `Lkrw;` callback de speech level (já patchado: `ramblerAutoStopCallbackLevelBody`) | antes do `RAMBLER_AUTO_STOP_RUNTIME_ON_SPEECH_LEVEL` | `RamblerCaptureMonitor.onLevel(boolean ramblerSession, int level)` — **sempre**, não só com Auto Stop armado |
| H2 | `Lfiu;->fW()V` | entrada, `p0` | `RamblerRecovery.onListeningStop(Object fiu)` (decide L1 antes da leitura de `Lndf;->L`) |
| H3 | flag `agentic_dictation_ignore_start_of_speech` | `RamblerEnhancementsSettings.override` | retorna `RamblerRecovery.ignoreSosForCurrentSession()` (por sessão, não global) |
| H4 | `Lfiu;->d(Lsna;)V` | no label `:goto_5` (antes do log "onVoiceError: action=%s"), registrador da ação | `Object RamblerRecovery.adjustErrorAction(Object fiu, Object sna, Object action)` |
| H5 | `Lfiu;->y()V` | entrada, `p0` | `RamblerRecovery.onAbort(Object fiu)` (classifica, retém) |
| H6 | `Lfiu;->z(Z)V` | entrada | `RamblerRecovery.onDeactivationAbort()` (marca causa = DEACTIVATION) |
| H7 | `Lfiu;->m(Lojj;)Z` | antes de `y()` no ramo `-0x2752` | `RamblerRecovery.markAbortCause(ABORT_COMPOSING)` |
| H8 | `Lfip;->a(Lmsa;Lmsa;)V` | antes de `y()` | `markAbortCause(MODE_SWITCH)` |
| H9 | `Lfeu;->run()` `:pswitch_15` | antes de `Lfmf;->c.run()` | `markAbortCause(NO_SOS)` |
| H10 | `Lfiu;->j(Labhx;Lsmg;String)V` | entrada, `p0..p1` | `RamblerRecovery.onVoiceTextEntry(Object fiu, Object result)` — Fase 0: só contadores; Fase 3: preserva texto final quando `ai()` = false |
| H11 | `Lfiu;->fH(...)Z` (onActivate) / `RamblerEditorSession.onInputViewStarted` | saída | `RamblerRecovery.onEditorReady()` (oferta de recuperação no mesmo editor) |
| H12 | cancelamento deliberado do usuário | **[D]** — candidato `Lkoe;->x(Context,IZ)V` ("exit_dictation_mode", envia `-0x2752`) | `markAbortCause(USER)` |

Já existentes e mantidos: `RAMBLER_ON_VOICE_START/STOP/ERROR`, `RAMBLER_CANCEL` (hoje = abort),
`RAMBLER_CAN_APPEND`, `RAMBLER_AFTER_APPEND`, `RAMBLER_PROCESS_COMMIT_TEXT`,
`RAMBLER_ON_INPUT_VIEW_STARTED`. Bindings novos em `GboardMethodTarget` com assinatura
exata + string de log como âncora (ex.: "onListeningStop", "abortVoiceSession",
"onVoiceError: action=%s"); campos lidos por nome resolvido dinamicamente
(`RamblerDynamicResolver`/`RamblerDynamicConfig`), com fallback = feature inativa.

### 3.2 Community (`extensions/extension/.../rambler/`)
- **Novo** `RamblerCaptureMonitor.java`: por geração — `frames`, `speechFrames`
  (`level ≥ GboardRamblerAutoStopRuntime.SPEECH_LEVEL`), `maxLevel`, `firstSpeechMs`.
  `GboardRamblerAutoStopRuntime.shouldRestartOnSpeech` continua idêntico (só lê o mesmo
  nível); remover a dependência de `armedSeconds > 0` apenas para a contagem do monitor.
- **Novo** `RamblerRecovery.java`: máquina de estados (§5), classificação de aborto, decisão de
  ação, retenção, oferta de recuperação. Reflexão isolada aqui.
- `RamblerTextPipeline`: `cancel()` passa a consultar a causa (`USER` = descarte;
  demais = `RECOVERABLE`); `notifyNotInserted` ganha variantes de mensagem.
- `RamblerEnhancementsSettings.override`: caso `agentic_dictation_ignore_start_of_speech`
  (H3) e `agentic_dictation_deactivation_delay_ms` (§4, L2).
- Configurações: toggle "Recuperar ditados interrompidos" (padrão **ligado** — é correção de
  P0, não feature nova) em Configurações Community, coberto pelo backup.

---

## 4. Estratégia por categoria de falha

**L1 — sem start-of-speech na confirmação.**
1. Em H2, ler `RamblerCaptureMonitor` da geração:
   - `speechFrames > 0` (houve energia de fala) → `ignoreSos = true` para esta sessão. Com
     isso o nativo segue o próprio caminho `fW()` "no SoS … flag for ignoring SoS is enabled"
     (`fiu.F = true`, prepara commit) e `handleIdlingState` não cancela. **Sem fabricar SoS.**
   - `frames > 0 && speechFrames == 0` → captura silenciosa: manter cancelamento nativo e
     mostrar "O microfone não captou fala. Verifique o microfone/Bluetooth e tente de novo."
   - `frames == 0` → captura não iniciou: cancelamento nativo + "A captura de áudio não
     iniciou." (sem retry: não há áudio).
2. Resultado posterior: se o servidor devolver vazio, o nativo emite `EMPTY_RESULT` e o
   retry automático do cache (§1.3) roda uma vez. Se nada chegar em **12 s** após o stop
   (timer único, `Handler` main, cancelado em qualquer `onVoiceText`/erro/abort), H4/Fase 2
   aciona o mesmo retry nativo `fiu.E(RETRY, false)`; falhou de novo → estado `FAILED` (§5).
3. Captura normal (SoS recebido) não passa por nada disso: zero atraso.

**L2 — teclado fecha / troca de teclado / troca de app.**
- Retorno rápido: forçar `agentic_dictation_deactivation_delay_ms` = **3000** quando a
  recuperação está ligada. O nativo já cancela o `z()` agendado se `fH` (onActivate) vier antes
  (`fiu.H()`, linha 9496). A identidade de editor continua valendo: voltar para outro app não
  insere nada (guarda existente → histórico + aviso).
- Além do prazo: `z()` aborta; H6 marca `DEACTIVATION`; H5 retém o áudio (§5). Ao voltar ao
  **mesmo** editor (H11 + `RamblerEditorSession.Identity.sameEditor`), oferecer a recuperação.

**L3/L4 — recarga do editor / troca de modo.**
- H7/H8 marcam a causa. Se a identidade do editor após a recarga for equivalente
  (`sameEditor`), tratar como L2 (retenção + oferta). Se mudou de editor, reter e oferecer só
  quando o editor original voltar; nunca no novo.

**L5/L6 — resultado após perda de foco ou aborto.**
- Fase 0 instrumenta H10 para provar se `fiu.j` é chamado após `y()` e com `ai()` falso.
- Se sim (L5): em H10, quando `ai()` é falso e o span final existe (`Labib;->d == true`,
  texto em `Labib;->c`), gravar o texto **no Histórico de ditado** associado à sessão original
  e mostrar "Ditado salvo no Histórico (o teclado foi fechado)". Sem commit.
- Se `fiu.j` não for chamado (L6 descartado antes): a recuperação é pelo áudio retido (§5).

**L7/L8 — erro com ação NEW_SESSION.**
- H4: se a geração tem `speechFrames > 0` e há cache (`fiu.O(false)` ou `O(true)` não vazio):
  - `EMPTY_RESULT` com transcrição parcial → **RETRY_CHIP** (mantém o texto parcial e
    oferece retry do áudio completo) em vez de NEW_SESSION.
  - `RECOGNITION_AUDIO_ERROR`/`AUDIO_FOCUS_FAILURE`/`SYSTEM_SILENCED` → manter NEW_SESSION
    (o áudio é suspeito), mas mensagem explícita e áudio retido por 2 min para um retry manual.
  - `SAFETY_BLOCKAGE` e `SERVER_QUOTA_DRAINED` → não alterar.

**L9 — captura silenciosa / Bluetooth / Android Auto.**
- Detecção via H1 (nível de fala do próprio reconhecedor; sem ler PCM, sem 2º gravador).
- Mensagem acionável (L1). A escolha de rota do microfone continua no backlog E3; registrar
  na instrumentação a rota escolhida por `Ltla;` (metadado) **[D]**.

**Cancelamento deliberado vs falha.**
- Todo aborto passa por `fiu.y()`. A causa é marcada antes por H6–H9/H12. Sem causa marcada
  = `UNKNOWN`, tratado como recuperável (retém; não insere; oferta só no mesmo editor).
- `USER` (H12, confirmar na Fase 0) = descarte imediato da retenção, sem aviso.

**Opções de recuperação funcionais (UI).**
- Reaproveitar o chip nativo de retry: `flz.n(Context, Lsna;, Lflr;->d)` (RETRY_CHIP), cuja
  ação chama `fiu.E(...)` → `Lfit` com o cache. Para a oferta pós-retorno (L2/L3), mostrar o
  mesmo estado ERROR com RETRY_CHIP via `Lflt;->A(Lfmg;->g)` + `fmf.a().n(...)`
  (sequência de `fiu.d`, linhas 8916–8954). Se a UI nativa não puder ser reaberta sem sessão
  **[D]**, fallback: toast + ação "Recuperar" na faixa da Community (barra já existente).
- Para retido fora do cache nativo (§5), o retry constrói `new Lfit(fiu, byte[] s3,
  byte[] lite, Lfib;->d, 1)` e chama `a(fiu.g, fiu.c)` — mesmo código nativo de retry.

---

## 5. Máquina de estados e retenção temporária

Estados por geração (`RamblerRecovery`):

```
IDLE → CAPTURING (onVoiceStart)
CAPTURING → STOPPING (onListeningStop/H2)
STOPPING → AWAITING_RESULT (SoS ou ignoreSos)      | → DISCARDED (silêncio/sem frames, com aviso)
AWAITING_RESULT → COMMITTED (afterAppend ok)        | → RETRYING (EMPTY_RESULT/timeout 12 s)
RETRYING → COMMITTED | FAILED
CAPTURING|STOPPING|AWAITING_RESULT → ABORTED(cause)  (H5)
ABORTED(USER) → DISCARDED
ABORTED(outra) → RETAINED → OFFERED (mesmo editor) → RETRYING | EXPIRED | DISCARDED (usuário)
FAILED → RETAINED (oferta) | DISCARDED
COMMITTED/DISCARDED/EXPIRED → IDLE
```

**Política de retenção (somente memória, nunca disco/log):**
1. Fonte primária: o próprio `AudioCache` nativo (nenhuma cópia) enquanto não houver novo
   `startRecognition`.
2. Cópia só quando necessária: em H5 (aborto recuperável) e no início de uma **nova** sessão
   enquanto houver item `RETAINED`, copiar `fiu.O(false)` e `fiu.O(true)` (reflexão no
   método privado) para `byte[]` do runtime — **somente se a Fase 0 provar** que o cache é
   limpo antes do retorno do usuário.
3. Limites: 1 item retido; teto 24 MB somados (acima disso: não reter, avisar "Ditado longo
   demais para recuperar; texto parcial salvo no Histórico"); TTL 10 min.
4. Descarte: recuperação com commit ok, cancelamento deliberado, TTL, nova recuperação,
   `onDestroy` da extensão (`fiu.c()`), toggle desligado. Zerar arrays (`Arrays.fill`) ao
   descartar.
5. Logs: só `generation`, estado, causa, tamanhos em bytes, contadores.

---

## 6. Fases (agrupadas por dependência; uma CI por fase)

**Fase 0 — instrumentação de diagnóstico (pré-requisito das decisões [D]).**
H1 (contadores sempre), H2, H5–H10 só com log de metadados; adicionar em H5 o nome da classe e
método dos 4 primeiros frames do stack (sem argumentos). Logar tamanho de `O(false)`/`O(true)`
em H2, H5 e no próximo `fH`. Entregar MPP com SHA (A1). Roteiro §8.1.

**Fase 1 — L1 + L9 (não depende de diagnóstico além da Fase 0).**
`RamblerCaptureMonitor`, H3 por sessão, mensagens de silêncio/sem captura, timer de 12 s com
retry nativo único. Testes unitários do monitor e da decisão.

**Fase 2 — ações de erro (L7/L8).** H4 `adjustErrorAction` + testes de tabela (sna × estado →
ação). Não muda ações de SAFETY_BLOCKAGE/QUOTA.

**Fase 3 — ciclo de vida (L2–L6).** Delay de desativação 3000 ms, marcação de causa,
retenção (cópia só se a Fase 0 exigir), oferta no mesmo editor, preservação do texto final em
H10 conforme resultado da Fase 0, distinção `USER`.

**Fase 4 — limpeza.** Remover logs de diagnóstico que não forem necessários; manter
contadores agregados.

---

## 7. Limitações técnicas reais

- Retry do áudio depende do cache nativo ou da cópia; se o cache for limpo no shutdown de
  desativação e a cópia não for feita antes (Fase 3), não há recuperação.
- Memória: cache sem limite; ditados longos (≥ 10 min) custam ≈ 20 MB **[H]**; a cópia
  dobra esse custo temporariamente — por isso o teto de 24 MB.
- Fallback offline só existe se houver pacote on-device para o idioma (`fallbackAvailable`).
- Captura silenciosa por rota (BT/carro) é detectável, não corrigível aqui (E3).
- `-0x2752` é usado por vários componentes (`krm`, `koe`, `iqh`, `rfl`…): a causa exata de cada
  aborto depende da Fase 0.
- Nomes ofuscados: qualquer atualização do APK invalida os bindings (falha = feature inativa).

---

## 8. Testes e critérios de aprovação física

### 8.1 Unitários (harness local + CI)
- Monitor: sessão sem frames / só silêncio / com fala → decisão `DISCARD_NO_CAPTURE`,
  `DISCARD_SILENT`, `IGNORE_SOS`.
- `adjustErrorAction`: tabela completa de `Lsna` relevantes × (`speechFrames`, cache, `N()`).
- Máquina de estados: todas as transições do §5, TTL, teto de memória, descarte com
  `Arrays.fill`.
- Identidade: recuperação oferecida só com `sameEditor`; nunca em outro pacote.
- Timer de 12 s cancelado por resultado/erro/abort.

### 8.2 Roteiro físico (cada item com `logcat -s RamblerSession RamblerRecovery`)
1. Ditado normal curto e longo (> 1 min): commit imediato, sem atraso perceptível.
2. Falar e apertar OK em < 1 s (reproduz L1): texto inserido ou recuperado; nunca descarte
   silencioso.
3. Apertar OK sem falar: cancelamento + aviso "não captou fala".
4. Microfone bloqueado/BT de carro ou fone BT sem mic: aviso de captura silenciosa.
5. Modo avião durante o ditado: retry automático do cache ou chip de retry; após reconectar,
   retry recupera o texto.
6. Trocar de app por < 3 s e voltar: sessão continua; texto no app original.
7. Trocar de app e ficar > 3 s; voltar ao mesmo campo: oferta de recuperação → retry insere
   no campo original.
8. Trocar de app e ditar no outro app: nada é inserido no outro app a partir da sessão
   anterior; histórico preservado.
9. Cancelamento deliberado (X/fechar ditado): descarte, sem oferta.
10. Termux ↔ ChatGPT e ditados consecutivos (regressão da identidade aprovada).

**Critério de aprovação:** 0 perdas silenciosas nos itens 2, 5, 6, 7; 0 inserções em editor
diferente (item 8); descarte correto em 3 e 9; nenhum atraso perceptível em 1; logs sem PCM
nem texto. Nada é marcado como validado sem a coleta física.

---

## Contra-referência para o Sonnet (continuação)

1. A6 (aviso aos 600 s) está especificado em `PORTING_PLAN_GLYPHCHEMY_1883.md` §A6: pode
   implementar já, na R1.
2. Opção 1 confirmada como ordem: seguir A1, A6, instrumentação A4 e B1; **acrescentar a
   Fase 0 deste documento** à mesma rodada (só instrumentação). Fases 1–3 vêm depois da
   coleta física da Fase 0.
3. Correções ao `P0_RAMBLER_RECOVERY_FINDINGS.md`:
   - `agentic_dictation_enable_auto_parallel_retry` já é forçado pela Community (chave
     "retry", padrão ligado). Não é necessário forçar de novo.
   - "Replay do PCM": existe nativamente (`Lfit` ParallelRetryPlan) — §1.3.
   - Os quatro chamadores de `abortVoiceSession` estão classificados no §2/§3 (H5–H9, H12).
   - Forçar `ignore_start_of_speech` globalmente **não** é a correção: a decisão é por sessão
     (H3) com base em energia de fala real.
4. Branch: o trabalho vai para o PR #51 (`ccr-d18f4b11-nvqnxn`), que já contém o commit
   `35594e5` com os achados. Publicar em outra branch só com autorização do usuário.
