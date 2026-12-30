# P0 — Recuperação de ditados do Rambler: achados estáticos (21/12/2026)

Status: **investigação, nada implementado.** Smali de referência: `assc0d3r/glyphchemy`
`rea-1883-release-smali/` (versionCode 176125038). Tudo abaixo é leitura estática do smali,
sem prova em dispositivo. Os nomes são ofuscados e valem só para esta versão.

## 1. Cancelamento "closing without start-of-speech" (A2, log 02:36:58)

- `smali_classes2/feu.smali` `:pswitch_15` (`RamblerUiManager.handleIdlingState`, linha ~1800):
  se `Lfmf;->f == Lfmg;->b` (estado ouvindo sem fala detectada) **e** a flag
  `agentic_dictation_ignore_start_of_speech` (`Lndf;->L`, default `false`) é `false`, executa
  `Lfmf;->c:Runnable.run()` = o cancelamento logado ("Calling cancellation due to closing
  without start-of-speech"). Com a flag `true` o ramo é pulado e segue para
  `Lflz;->d()` / `k(...)` (fechamento normal).
- Hipótese de correção de baixo custo: forçar essa flag para `true` via
  `GboardRamblerStockPolicy.TOOLS` / `RamblerEnhancementsSettings.override()` (o getter de flags
  já é interceptado por `GboardAdvancedVoiceRuntime.afterFlagValue`). **Não testada.** Perguntas
  abertas: o que acontece com sessão realmente sem fala (resultado vazio? aviso nativo?) e se o
  estado `Lfmg;->b` ocorre também quando há áudio mas o VAD/heartbeat atrasou (caso do log).

## 2. Flags de retry/cache/fallback: valores padrão e consumidores

| Flag | Campo | Padrão APK | Consumidores |
|---|---|---|---|
| `enable_pcm_audio_caching_for_offline_fallback` | `Lndf;->g` | **true** | `fiu.O(Z)[B` (escolhe `Lsme;->b` vs `a` ao ler o cache PCM de `Lfjh`), `slz` |
| `agentic_dictation_enable_auto_parallel_retry` | `Lndf;->P` | false | `fiu.E(Lflr;Z)Z` (7291), `fiu` 8578/8751, `feu` 1615, `fkk` 1414 → `fiu.v(ZLfib;)Lfis;` |
| `jetson_defer_error_propagation_on_network_failure` | `Lndf;->Q` | true | `kum` 184 |
| `jetson_no_network_fallback_strategy` | `Lndf;->M` | long | `fbb`, `fkl`, `fke` |
| `agentic_dictation_enable_seamless_fallback` | `Lndf;->K` | false | **nenhum consumidor encontrado** (provável no-op nesta versão) |
| `agentic_dictation_max_server_retries` | — | -1 | não rastreado |
| `agentic_dictation_cancel_dictation_on_voice_unavailable_field` | `Lndf;->au` | true | `fni` 2964, `fnm` 2497 |
| `agentic_dictation_persist_ui_on_keyboard_switch` | `Lndf;->at` | true | não rastreado |

Atenção: o plano dizia que `enable_pcm_audio_caching_for_offline_fallback` e
`jetson_defer_error_propagation_on_network_failure` "já são forçados"; o padrão do APK já é
`true`, então forçá-los não muda nada. Só `P` (auto parallel retry) muda de fato. Falta provar
se `fiu.v(ZLfib;)` com `true` realmente reenvia o PCM em cache após `ERR_CONNECTION_CLOSED`
e se `fallbackAvailable=false` é consequência de `M` ou de ausência de reconhecedor offline.

## 3. Onde o texto final é descartado sem commit

- `fiu.j(Labhx;Lsmg;Ljava/lang/String;)V` = `AgenticDictationExtension.onVoiceText`
  (linha ~11322). Primeiro teste: `Lojv;->ai()Z` (extensão ativada). Se `false`, loga
  **"Extension is not activated, skipping onVoiceText"** e retorna: o resultado final é perdido.
  Esse é o caminho candidato para "perda de foco / teclado fecha → texto some".
- Estrutura do argumento: `Labhx;->b:Laaxu` (lista protobuf de spans); exige exatamente 1 span
  `Labib` com `d == true` (finalizado) e bit `0x40` em `b` (VoiceAction). Texto do span:
  `Labib;->c:String` (usado com `trim()` em `fiu.G`, linha ~987). `Labib;->f` é outra String
  (semântica não confirmada).
- Já existente na Community: `RamblerTextPipeline.processCommitText` guarda no histórico antes
  da guarda de editor. Ele só roda se o commit é alcançado; o ramo acima nunca chega lá.

## 4. Quem chama `abortVoiceSession` (`fiu.y()V`)

Quatro chamadores: `fiu.m(Lojj;)Z` (tecla interna `-0x2752` / -10066; também ocorre em
`rfl`, `krm`, `qgj`, `koe`, `krl`, `iqp`, `iqh` — significado **não confirmado**),
`fiu.z(Z)V`, `fip.a(Lmsa;Lmsa;)V` (mudança de estado, passa por `Lmsa;->e`), `ffl.run()`
(Runnable de desativação atrasada). A Community hoje trata todo `abortVoiceSession` como
cancelamento definitivo (`RamblerTextPipeline.cancel()`), inclusive RELOAD/troca de teclado.
Distinguir cancelamento deliberado × ciclo de vida exigiria um marcador no caminho do usuário
(não identificado com certeza) ou inspeção do chamador. **Não implementado.**

## 5. Cache PCM / replay

`fiu.O(Z)[B` lê bytes do cache de `Lfjh` (`Lfjh;->f(Lsme;)[B`), mas não foi mapeado: quando o
cache é limpo, se cobre o ditado inteiro, nem quem o reenvia (`fiu.v`/`Lfis`). Não há ainda
ponto de integração verificado para "Tentar novamente" com reaproveitamento de áudio.

## 6. Proposta de passos (para quem investigar)

1. Provar com coleta física o efeito de `ignore_start_of_speech = true` (frase curta + OK; OK
   sem fala).
2. Confirmar em `fiu.v`/`Lfis`/`Lfjh` se o retry paralelo reutiliza o PCM e em que transição o
   cache é liberado; confirmar a origem de `fallbackAvailable`.
3. Ponto de preservação de texto: hook na entrada de `fiu.j` (extrair `Labib;->c` quando
   `d == true`) + verificação com prazo (histórico/aviso se nenhum commit ocorreu). Resolver
   campos dinamicamente (padrão `RamblerDynamicResolver`/`RamblerDynamicConfig`).
4. Só então classificar aborto deliberado × RELOAD.

Instrumentação sugerida (metadados apenas): estado do ciclo (`start`, `stop`, `onVoiceText`
recebido, `ai()` ativo/inativo, commit), valores efetivos das flags da tabela do §2, duração.
