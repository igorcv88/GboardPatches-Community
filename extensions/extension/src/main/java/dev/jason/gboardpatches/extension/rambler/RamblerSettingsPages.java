package dev.jason.gboardpatches.extension.rambler;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.*;
import java.util.*;

/**
 * Rambler productivity settings as real Community pages (sections, switches, selectors and
 * sub-pages) instead of chained dialogs. Every row says what it does and gives a concrete example.
 */
public final class RamblerSettingsPages {
    private RamblerSettingsPages() {}

    /** Page builder; sections are rebuilt on every refresh so values always reflect storage. */
    interface Body { List<Section> build(FeatureHost host, Context context); }

    static final class Page implements Feature {
        private final String title;
        private final String summary;
        private final Body body;
        private final Runnable onVisible;
        Page(String title, String summary, Body body) { this(title, summary, body, null); }
        Page(String title, String summary, Body body, Runnable onVisible) {
            this.title = title; this.summary = summary; this.body = body; this.onVisible = onVisible;
        }
        @Override public String getEntryTitle() { return title; }
        @Override public String getEntrySummary() { return summary; }
        @Override public void onVisible(FeatureHost host) { if (onVisible != null) onVisible.run(); }
        @Override public Screen buildScreen(FeatureHost host) {
            return new Screen(title, "Rambler", title, summary, List.of(), body.build(host, host.getContext()),
                    RefreshPolicy.none(), PanelStyle.FLAT);
        }
    }

    /** Entry used by Advanced Voice. */
    public static void open(FeatureHost host) { GboardPatchesSettingsContract.openFeature(host, root()); }
    public static Feature rootFeature() { return root(); }

    /** Prompt manager page, opened directly from the keyboard's Writing Tools panel. */
    public static Feature promptsFeature() { return prompts(); }

    private static NavigationRow nav(FeatureHost host, String title, String summary, Feature page) {
        return new NavigationRow(title, summary, true, () -> GboardPatchesSettingsContract.openFeature(host, page));
    }

    private static Section section(String title, String description, Row... rows) {
        return new Section(title, description, SectionStyle.DEFAULT, Arrays.asList(rows));
    }

    private static ToggleRow toggle(Context c, String title, String summary, String name, boolean fallback) {
        return new ToggleRow(title, summary, true, RamblerEnhancementsSettings.enabled(name, fallback), v -> {
            SharedPreferences p = RamblerEnhancementsSettings.preferencesOrNull(c);
            if (p == null || !p.edit().putBoolean(RamblerEnhancementsSettings.key(name), v).commit())
                throw new IllegalStateException("Unable to save Rambler setting");
        });
    }

    private static void putString(Context c, String name, String value) {
        SharedPreferences p = RamblerEnhancementsSettings.preferencesOrNull(c);
        if (p != null) p.edit().putString(RamblerEnhancementsSettings.key(name), value).apply();
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    // ------------------------------------------------------------------ root

    static Feature root() {
        return new Page("Rambler • Produtividade",
                "Ditado, edição por voz, instruções e Writing Tools do Rambler.",
                (host, c) -> List.of(
                        section("Ditado", null,
                                nav(host, "Comportamento do ditado",
                                        "Modo, duração máxima, retentativa e pontuação.", dictation()),
                                nav(host, "Histórico e recuperação",
                                        "Textos ditados recentes, sessões recuperadas e correções do dicionário.", history()),
                                nav(host, "Dicionário pessoal", "Nomes e termos que o reconhecimento deve acertar.", dictionary()),
                                nav(host, "Estatísticas", "Palavras, velocidade e tempo poupado.", stats())),
                        section("Edição por voz", null,
                                nav(host, "Atalhos de voz", "Diga uma expressão curta e insira um texto longo.", snippets()),
                                nav(host, "Localizar e substituir", "Corrige automaticamente o que o ditado erra sempre.", replacements()),
                                nav(host, "Comandos por aplicativo", "Onde “enviar” e “pesquisar” por voz podem agir.", commands())),
                        section("Instruções para a IA", null,
                                nav(host, "Instrução global", "Orientação aplicada a toda reescrita ditada.", globalInstruction()),
                                nav(host, "Instruções por aplicativo", "Regras diferentes para cada aplicativo.", appRules())),
                        section("Writing Tools", null,
                                nav(host, "Prompts personalizados", "Chips próprios no painel Writing Tools.", prompts()),
                                nav(host, "Diagnóstico do Writing Tools", "Mostra se os hooks nativos foram instalados.", diagnostics()))));
    }

    // -------------------------------------------------------------- dictation

    private static String modeLabel() {
        switch (RamblerEnhancementsSettings.mode()) {
            case "append": return "Somente acrescentar";
            case "native": return "Nativo";
            default: return "Cursor e seleção";
        }
    }

    private static Feature dictation() {
        return new Page("Comportamento do ditado", "Como o texto ditado é inserido e quando termina.", (host, c) -> {
            long minutes = RamblerEnhancementsSettings.number("minutes", 0);
            long days = Math.max(1, RamblerEnhancementsSettings.number("days", 1));
            return List.of(
                    section("Inserção", "Define onde o texto ditado entra no campo.",
                            new SelectorRow("Modo de ditado",
                                    "Cursor e seleção: usa o cursor e o texto selecionado (ex.: selecione uma palavra e diga outra para trocá-la). "
                                            + "Somente acrescentar: nunca lê o campo, sempre adiciona ao final. Nativo: comportamento original do Gboard.",
                                    modeLabel(), true, () -> GboardPatchesSettingsContract.showChoiceDialog(host, "Modo de ditado",
                                    new String[]{"Cursor e seleção", "Somente acrescentar", "Nativo"},
                                    new String[]{"cursor", "append", "native"}, RamblerEnhancementsSettings.mode(), null, null,
                                    v -> { putString(c, "mode", v); GboardPatchesSettingsContract.refresh(host); })),
                            toggle(c, "Reselecionar após editar",
                                    "Depois de reescrever um trecho, mantém o resultado selecionado. Ex.: ditar “mais formal” e ainda poder ditar outra troca em seguida.",
                                    "reselect", false),
                            toggle(c, "Preservar texto reescrito ao reverter",
                                    "Ao desfazer uma reescrita, mantém a versão reescrita em vez de descartá-la.", "preserve", false)),
                    section("Duração e rede", null,
                            new SelectorRow("Duração máxima do ditado",
                                    "Ex.: 15 min deixa o ditado ativo por até 15 minutos. O servidor pode impor um limite próprio.",
                                    minutes == 0 ? "Nativa" : minutes + " min", true, () -> {
                                String[] values = {"0", "5", "10", "15", "20", "30", "60"};
                                String[] labels = {"Nativa", "5 min", "10 min", "15 min", "20 min", "30 min", "60 min"};
                                GboardPatchesSettingsContract.showChoiceDialog(host, "Duração máxima", labels, values,
                                        Long.toString(minutes), null, null,
                                        v -> { putString(c, "minutes", v); GboardPatchesSettingsContract.refresh(host); });
                            }),
                            toggle(c, "Recuperar áudio em falha de rede",
                                    "Se a conexão cair durante o ditado, tenta reenviar o áudio guardado em vez de perder a frase.", "retry", true)),
                    section("Pontuação", null,
                            toggle(c, "Remover ponto final",
                                    "Remove o ponto final que o ditado coloca. Ex.: “Até já.” vira “Até já”.", "period", false),
                            toggle(c, "Remover ponto em buscas",
                                    "Em campos de pesquisa, nunca deixa ponto no fim. Ex.: “pizzaria aberta agora.” vira “pizzaria aberta agora”.", "smart", true)),
                    section("Contexto e dados", null,
                            toggle(c, "Contexto do aplicativo",
                                    "Envia o nome do aplicativo para a IA ajustar o tom. Ex.: mais informal no chat, mais formal no e-mail. Aplicativos excluídos nunca enviam contexto.",
                                    "context", false),
                            nav(host, "Aplicativos sem contexto", "Escolha aplicativos que nunca enviam contexto.", appPicker(
                                    "Aplicativos sem contexto", "Marque os aplicativos que não devem enviar contexto.",
                                    () -> csv(RamblerEnhancementsSettings.value("exclude")),
                                    set -> putString(c, "exclude", String.join(",", set)))),
                            toggle(c, "Histórico local",
                                    "Guarda os textos ditados neste aparelho para consulta e correção.", "history", true),
                            new SelectorRow("Retenção do histórico",
                                    "Quanto tempo os textos ficam guardados. Ex.: 7 dias apaga automaticamente o que for mais antigo.",
                                    days + (days == 1 ? " dia" : " dias"), true, () -> GboardPatchesSettingsContract.showChoiceDialog(host,
                                    "Retenção do histórico", new String[]{"1 dia", "3 dias", "7 dias", "14 dias", "30 dias", "90 dias"},
                                    new String[]{"1", "3", "7", "14", "30", "90"}, Long.toString(days), null, null,
                                    v -> { putString(c, "days", v); GboardPatchesSettingsContract.refresh(host); })),
                            toggle(c, "Estatísticas",
                                    "Conta palavras e velocidade apenas neste aparelho.", "stats", true),
                            toggle(c, "Menu extra na barra do Rambler",
                                    "Mostra um menu adicional na barra do Rambler com ações rápidas.", "overflow", false)));
        });
    }

    private static List<String> csv(String raw) {
        List<String> out = new ArrayList<>();
        for (String part : raw.split("[,;\\s]+")) if (!part.isEmpty()) out.add(part);
        return out;
    }

    // ---------------------------------------------------------------- apps

    /** Installed launcher apps: readable name plus package, selected with switches. */
    private static Feature appPicker(String title, String summary, java.util.function.Supplier<Collection<String>> get,
            java.util.function.Consumer<Set<String>> set) {
        return new Page(title, summary, (host, c) -> {
            Set<String> selected = new LinkedHashSet<>(get.get());
            PackageManager pm = c.getPackageManager();
            TreeMap<String, String> byLabel = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            try {
                Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                for (ResolveInfo r : pm.queryIntentActivities(main, 0))
                    byLabel.put(r.loadLabel(pm) + "\u0000" + r.activityInfo.packageName, r.activityInfo.packageName);
            } catch (Throwable ignored) { }
            for (String pkg : selected) if (!byLabel.containsValue(pkg)) byLabel.put(pkg + "\u0000" + pkg, pkg);
            List<Row> rows = new ArrayList<>();
            for (Map.Entry<String, String> e : byLabel.entrySet()) {
                String pkg = e.getValue();
                String label = e.getKey().substring(0, e.getKey().indexOf('\u0000'));
                rows.add(new ToggleRow(label, pkg, true, selected.contains(pkg), v -> {
                    Set<String> next = new LinkedHashSet<>(get.get());
                    if (v) next.add(pkg); else next.remove(pkg);
                    set.accept(next);
                }));
            }
            if (rows.isEmpty()) rows.add(new InfoRow("Nenhum aplicativo encontrado",
                    "O Android não listou aplicativos com ícone de launcher para o Gboard.", true));
            return List.of(section("Aplicativos instalados", null, rows.toArray(new Row[0])));
        });
    }

    // ---------------------------------------------------------------- history

    private static volatile List<VoiceHistory.Entry> historyRows = Collections.emptyList();
    private static volatile String historyQuery = "";

    private static Feature history() {
        return new Page("Histórico e recuperação",
                "Textos ditados recentes e sessões recuperadas após interrupções. Toque em um item para copiar ou ensinar o dicionário.",
                (host, c) -> {
                    VoiceHistory.page(c, historyQuery, Long.MAX_VALUE, rows -> {
                        if (rows.size() != historyRows.size() || (!rows.isEmpty() && rows.get(0).id != historyRows.get(0).id)) {
                            historyRows = rows;
                            GboardPatchesSettingsContract.refresh(host);
                        }
                    });
                    List<Section> sections = new ArrayList<>();
                    RamblerRecoveryRuntime.PendingRecoverySlot slot = RamblerRecoveryRuntime.pendingSlot();
                    if (slot != null) {
                        List<Row> recRows = new ArrayList<>();
                        if (slot.state == RamblerRecoveryRuntime.State.RETRY_AVAILABLE) {
                            recRows.add(new InfoRow("Áudio aguardando retentativa",
                                    "O áudio de um ditado interrompido foi preservado (" + slot.originPackage + ").", true));
                            recRows.add(new CommandRow("Tentar novamente",
                                    "Reenvia o áudio salvo ao reconhecedor sem precisar ditar novamente.", true, () -> {
                                        RamblerRecoveryRuntime.retryPendingRecovery();
                                        GboardPatchesSettingsContract.refresh(host);
                                    }));
                            recRows.add(new DangerRow("Descartar áudio",
                                    "Apaga o áudio temporário retido.", true, () -> {
                                        RamblerRecoveryRuntime.discardPending();
                                        GboardPatchesSettingsContract.refresh(host);
                                    }, "Descartar áudio?", "O áudio salvo para retentativa será removido."));
                        } else if (slot.text != null && !slot.text.isEmpty()) {
                            recRows.add(new DetailRow("Ditado recuperado (" + slot.originPackage + ")", slot.text, true));
                            recRows.add(new CommandRow("Copiar texto recuperado",
                                    "Copia para a área de transferência e limpa o aviso.", true, () -> {
                                        RamblerRecoveryRuntime.copyPending(c);
                                        GboardPatchesSettingsContract.refresh(host);
                                    }));
                            recRows.add(new CommandRow("Descartar aviso",
                                    "Oculta este banner mantendo o texto salvo no histórico local.", true, () -> {
                                        RamblerRecoveryRuntime.discardPending();
                                        GboardPatchesSettingsContract.refresh(host);
                                    }));
                        }
                        if (!recRows.isEmpty()) {
                            sections.add(section("Recuperação pendente", null, recRows.toArray(new Row[0])));
                        }
                    }
                    List<Row> list = new ArrayList<>();
                    for (VoiceHistory.Entry e : historyRows) {
                        list.add(new NavigationRow(clip(e.text.replace('\n', ' '), 80),
                                e.app + " • " + android.text.format.DateFormat.format("dd/MM/yyyy HH:mm", e.time).toString(),
                                true, () -> GboardPatchesSettingsContract.openFeature(host, historyEntry(e))));
                    }
                    if (list.isEmpty()) list.add(new InfoRow("Sem textos",
                            RamblerEnhancementsSettings.enabled("history", true)
                                    ? "Nada ditado ainda (ou nada corresponde à busca)."
                                    : "O histórico local está desligado em Comportamento do ditado.", true));
                    sections.add(section("Busca", null,
                            new SelectorRow("Buscar texto ou aplicativo", "Ex.: “reunião” lista só ditados com essa palavra.",
                                    historyQuery.isEmpty() ? "Tudo" : historyQuery, true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Buscar", "texto ou aplicativo", historyQuery,
                                            v -> { historyQuery = v.trim(); historyRows = Collections.emptyList(); GboardPatchesSettingsContract.refresh(host); }))));
                    sections.add(section("Ditados recentes", null, list.toArray(new Row[0])));
                    sections.add(section("Limpeza", null, new DangerRow("Apagar todo o histórico", "Remove todos os textos guardados.", true,
                            () -> { VoiceHistory.remove(c, 0); historyRows = Collections.emptyList(); GboardPatchesSettingsContract.refresh(host); },
                            "Apagar histórico?", "Todos os textos ditados guardados serão removidos.")));
                    return sections;
                }, () -> historyRows = Collections.emptyList());
    }

    private static Feature historyEntry(VoiceHistory.Entry e) {
        return new Page(clip(e.app, 40), "Texto ditado em " + e.app, (host, c) -> List.of(
                section("Texto", null, new DetailRow("Ditado", e.text, true)),
                section("Ações", null,
                        new CommandRow("Copiar", "Copia o texto para a área de transferência.", true, () -> {
                            c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Rambler", e.text));
                            GboardPatchesSettingsContract.showMessage(host, "Copiado");
                        }),
                        new CommandRow("Corrigir e aprender",
                                "Digite o trecho errado e a forma certa. Ex.: errado “claud”, certo “Claude”.", true, () ->
                                GboardPatchesSettingsContract.showTextInputDialog(host, "Trecho incorreto", "como foi ditado", "", from -> {
                                    if (from.trim().isEmpty()) return;
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Forma correta", "como deveria ser", from.trim(), to -> {
                                        if (to.trim().isEmpty()) return;
                                        String choice = "both";
                                        if (!RamblerMuseStatsBridge.addWords(c, Collections.singleton(to.trim())))
                                            GboardPatchesSettingsContract.showMessage(host, "Falha ao gravar no dicionário");
                                        RamblerTextPipeline.upsertReplaceRule(c, new RamblerTextPipeline.ReplaceRule(
                                                null, from.trim(), to.trim(), false, false, Collections.emptyList(), true));
                                        GboardPatchesSettingsContract.showMessage(host, "Correção salva no dicionário e em Localizar e substituir");
                                    });
                                })),
                        new DangerRow("Excluir este texto", "Remove apenas este item.", true,
                                () -> { VoiceHistory.remove(c, e.id); historyRows = Collections.emptyList(); GboardPatchesSettingsContract.refresh(host); },
                                "Excluir?", "O texto será removido do histórico."))));
    }

    // ------------------------------------------------------------- dictionary

    private static Feature dictionary() {
        return new Page("Dicionário pessoal", "Palavras que o reconhecimento de voz deve aprender. Ex.: nomes de pessoas, marcas e siglas.",
                (host, c) -> {
                    List<String> words = RamblerMuseStatsBridge.readWords(c);
                    List<Row> list = new ArrayList<>();
                    if (words == null) list.add(new InfoRow("Dicionário indisponível",
                            "O dicionário nativo ainda não respondeu. Abra o Gboard num campo de texto e tente de novo.", true));
                    else for (String w : words) list.add(new DangerRow(w, "Toque para remover do dicionário.", true,
                            () -> { RamblerMuseStatsBridge.removeWord(c, w); GboardPatchesSettingsContract.refresh(host); },
                            "Remover palavra?", "“" + w + "” sai do dicionário pessoal."));
                    if (words != null && words.isEmpty()) list.add(new InfoRow("Vazio", "Nenhuma palavra adicionada.", true));
                    return List.of(
                            section("Adicionar", null, new CommandRow("Adicionar nomes",
                                    "Um nome por linha. Ex.: “Igor” e “Gboard” em linhas separadas.", true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Adicionar ao dicionário", "um por linha", "", v -> {
                                        if (!RamblerMuseStatsBridge.addWords(c, RamblerMuseStatsBridge.parseWordList(v)))
                                            GboardPatchesSettingsContract.showMessage(host, "Falha ao gravar no dicionário");
                                        GboardPatchesSettingsContract.refresh(host);
                                    }))),
                            section("Palavras", null, list.toArray(new Row[0])));
                });
    }

    private static Feature stats() {
        return new Page("Estatísticas", "Calculadas e guardadas apenas neste aparelho.", (host, c) -> {
            RamblerDictationStats.StatsSnapshot s = RamblerDictationStats.readSnapshot(c);
            return List.of(section("Ditado", null,
                    new DetailRow("Palavras ditadas", s.totalWords + " em " + s.totalSessions + " sessões", true),
                    new DetailRow("Velocidade média", s.averageWpm() + " palavras/min", true),
                    new DetailRow("Latência média", s.averageLatencyMs() + " ms", true),
                    new DetailRow("Tempo poupado", s.estimatedTimeSavedMs(40) / 1000 + " s (comparado a digitar 40 palavras/min)", true)));
        });
    }

    // ------------------------------------------------------------- voice edit

    private static Feature snippets() {
        return new Page("Atalhos de voz", "Ex.: diga “meu e-mail” e o ditado insere o endereço completo.", (host, c) -> {
            List<Row> list = new ArrayList<>();
            for (RamblerTextPipeline.SnippetRule r : RamblerTextPipeline.readSnippets(c))
                list.add(new DangerRow(r.trigger, clip(r.expansion, 90), true,
                        () -> { RamblerTextPipeline.deleteSnippet(c, r.id); GboardPatchesSettingsContract.refresh(host); },
                        "Excluir atalho?", "“" + r.trigger + "” deixará de expandir."));
            if (list.isEmpty()) list.add(new InfoRow("Nenhum atalho", "Adicione o primeiro abaixo.", true));
            return List.of(section("Novo", null, new CommandRow("Adicionar atalho", "Expressão falada e texto inserido.", true, () ->
                            GboardPatchesSettingsContract.showTextInputDialog(host, "Expressão falada", "ex.: meu e-mail", "", a -> {
                                if (a.trim().isEmpty()) return;
                                GboardPatchesSettingsContract.showTextInputDialog(host, "Texto inserido", "ex.: nome@exemplo.com", "", b -> {
                                    RamblerTextPipeline.upsertSnippet(c, new RamblerTextPipeline.SnippetRule(null, a.trim(), b, true));
                                    GboardPatchesSettingsContract.refresh(host);
                                });
                            }))),
                    section("Atalhos", "Toque num atalho para excluí-lo.", list.toArray(new Row[0])));
        });
    }

    private static Feature replacements() {
        return new Page("Localizar e substituir", "Ex.: troque sempre “vc” por “você” depois do ditado.", (host, c) -> {
            List<Row> list = new ArrayList<>();
            for (RamblerTextPipeline.ReplaceRule r : RamblerTextPipeline.readReplaceRules(c))
                list.add(new DangerRow(r.find + " → " + r.replace, "Toque para excluir.", true,
                        () -> { RamblerTextPipeline.deleteReplaceRule(c, r.id); GboardPatchesSettingsContract.refresh(host); },
                        "Excluir regra?", "A substituição deixará de ser aplicada."));
            if (list.isEmpty()) list.add(new InfoRow("Nenhuma regra", "Adicione a primeira abaixo.", true));
            return List.of(section("Nova", null, new CommandRow("Adicionar substituição", "O que procurar e pelo que trocar.", true, () ->
                            GboardPatchesSettingsContract.showTextInputDialog(host, "Procurar", "ex.: vc", "", a -> {
                                if (a.trim().isEmpty()) return;
                                GboardPatchesSettingsContract.showTextInputDialog(host, "Substituir por", "ex.: você", "", b -> {
                                    RamblerTextPipeline.upsertReplaceRule(c, new RamblerTextPipeline.ReplaceRule(
                                            null, a.trim(), b, false, false, Collections.emptyList(), true));
                                    GboardPatchesSettingsContract.refresh(host);
                                });
                            }))),
                    section("Regras", null, list.toArray(new Row[0])));
        });
    }

    private static Feature commands() {
        return new Page("Comandos por aplicativo",
                "Controla onde comandos falados agem. Ex.: dizer “enter” só envia a mensagem no WhatsApp se ele estiver marcado.",
                (host, c) -> List.of(
                        section("Enviar por voz", "Palavras como “enviar”, ao final do ditado, tocam em Enviar.",
                                nav(host, "Aplicativos autorizados", "Onde o comando de envio pode agir.", appPicker("Aplicativos para enviar",
                                        "Marque onde “enviar” por voz é permitido.", () -> csv(RamblerEnhancementsSettings.value("Send")),
                                        set -> putString(c, "Send", String.join(",", set)))),
                                triggerRow(host, c, "Palavras de envio", "sendWords", "ex.: enviar, mandar")),
                        section("Pesquisar por voz", "Palavras como “pesquisar” executam a busca do campo.",
                                nav(host, "Aplicativos autorizados", "Onde o comando de busca pode agir.", appPicker("Aplicativos para pesquisar",
                                        "Marque onde “pesquisar” por voz é permitido.", () -> csv(RamblerEnhancementsSettings.value("Search")),
                                        set -> putString(c, "Search", String.join(",", set)))),
                                triggerRow(host, c, "Palavras de busca", "searchWords", "ex.: pesquisar, buscar"),
                                nav(host, "Pesquisa automática", "Aplicativos em que o ditado já pesquisa sozinho.", appPicker("Pesquisa automática",
                                        "Marque onde a pesquisa dispara ao terminar de ditar.", () -> csv(RamblerEnhancementsSettings.value("Auto")),
                                        set -> putString(c, "Auto", String.join(",", set)))))));
    }

    private static Row triggerRow(FeatureHost host, Context c, String title, String name, String hint) {
        String current = RamblerEnhancementsSettings.value(name);
        return new SelectorRow(title, "Lista separada por vírgulas, " + hint + ".", current.isEmpty() ? "Nenhuma" : clip(current, 24), true, () ->
                GboardPatchesSettingsContract.showTextInputDialog(host, title, hint, current,
                        v -> { putString(c, name, v.trim()); GboardPatchesSettingsContract.refresh(host); }));
    }

    // ------------------------------------------------------- AI instructions

    private static Feature globalInstruction() {
        return new Page("Instrução global", "Ex.: “Responda sempre em português do Brasil, tom cordial e objetivo.”",
                (host, c) -> {
                    String current = RamblerMuseStatsBridge.readCustomInstruction(c);
                    return List.of(section("Instrução", null,
                                    new DetailRow("Atual", current == null || current.isEmpty() ? "Nenhuma instrução definida." : current, true),
                                    new CommandRow("Editar instrução", "Vale para toda reescrita ditada, exceto nos aplicativos excluídos.", true, () ->
                                            GboardPatchesSettingsContract.showTextInputDialog(host, "Instrução global", "orientação para a IA",
                                                    current == null ? "" : current, v -> {
                                                        if (!RamblerMuseStatsBridge.writeCustomInstruction(c, v.trim()))
                                                            GboardPatchesSettingsContract.showMessage(host, "Não foi possível gravar");
                                                        GboardPatchesSettingsContract.refresh(host);
                                                    }))),
                            section("Exceções", null, nav(host, "Aplicativos excluídos",
                                    "Ex.: exclua o aplicativo do banco para que ele nunca receba a instrução global.",
                                    appPicker("Excluir da instrução global", "Marque os aplicativos que não recebem a instrução global.",
                                            () -> RamblerCustomInstructionRules.readDisabledApps(c),
                                            set -> RamblerCustomInstructionRules.writeDisabledApps(c, new ArrayList<>(set))))));
                });
    }

    private static Feature appRules() {
        return new Page("Instruções por aplicativo",
                "Ex.: no Gmail “Escreva formal, com saudação e despedida”; no WhatsApp “Informal e curto”.",
                (host, c) -> {
                    List<Row> list = new ArrayList<>();
                    for (RamblerCustomInstructionRules.Rule r : RamblerCustomInstructionRules.readRules(c))
                        list.add(nav(host, r.displayName(), clip(r.instruction, 70) + " • " + r.packages.size() + " app(s)", ruleEditor(r.id)));
                    if (list.isEmpty()) list.add(new InfoRow("Nenhuma regra", "Crie a primeira abaixo.", true));
                    return List.of(section("Nova", null, new CommandRow("Nova regra", "Escreva a instrução; depois escolha os aplicativos.", true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Instrução da regra", "como a IA deve escrever", "", v -> {
                                        if (v.trim().isEmpty()) return;
                                        RamblerCustomInstructionRules.Rule rule = new RamblerCustomInstructionRules.Rule(
                                                null, "Regra " + (RamblerCustomInstructionRules.readRules(c).size() + 1), v.trim(),
                                                Collections.emptyList(), true);
                                        RamblerCustomInstructionRules.upsertRule(c, rule);
                                        GboardPatchesSettingsContract.refresh(host);
                                    }))),
                            section("Regras", null, list.toArray(new Row[0])));
                });
    }

    private static RamblerCustomInstructionRules.Rule findRule(Context c, String id) {
        for (RamblerCustomInstructionRules.Rule r : RamblerCustomInstructionRules.readRules(c)) if (r.id.equals(id)) return r;
        return null;
    }

    private static Feature ruleEditor(String id) {
        return new Page("Regra por aplicativo", "Instrução e aplicativos desta regra.", (host, c) -> {
            RamblerCustomInstructionRules.Rule r = findRule(c, id);
            if (r == null) return List.of(section("Regra", null, new InfoRow("Regra removida", "Volte à lista.", true)));
            return List.of(
                    section("Conteúdo", null,
                            new SelectorRow("Nome", "Só para identificar a regra na lista.", r.displayName(), true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Nome", "ex.: E-mail", r.name, v -> {
                                        save(c, r, v.trim().isEmpty() ? r.name : v.trim(), r.instruction, r.packages, r.combineWithDefault);
                                        GboardPatchesSettingsContract.refresh(host);
                                    })),
                            new SelectorRow("Instrução", r.instruction, "Editar", true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Instrução", "como a IA deve escrever", r.instruction, v -> {
                                        if (!v.trim().isEmpty()) save(c, r, r.name, v.trim(), r.packages, r.combineWithDefault);
                                        GboardPatchesSettingsContract.refresh(host);
                                    })),
                            new ToggleRow("Combinar com a instrução global",
                                    "Ligado: a regra se soma à instrução global. Desligado: a regra substitui a global neste aplicativo.", true,
                                    r.combineWithDefault, v -> save(c, r, r.name, r.instruction, r.packages, v))),
                    section("Aplicativos", null, nav(host, "Escolher aplicativos", r.packages.size() + " selecionado(s)",
                            appPicker("Aplicativos da regra", "Marque onde a regra vale.",
                                    () -> { RamblerCustomInstructionRules.Rule cur = findRule(c, id); return cur == null ? List.<String>of() : cur.packages; },
                                    set -> { RamblerCustomInstructionRules.Rule cur = findRule(c, id);
                                        if (cur != null) save(c, cur, cur.name, cur.instruction, set, cur.combineWithDefault); }))),
                    section("Remoção", null, new DangerRow("Excluir regra", "Remove esta regra por aplicativo.", true,
                            () -> { RamblerCustomInstructionRules.deleteRule(c, id); GboardPatchesSettingsContract.refresh(host); },
                            "Excluir regra?", "A regra deixará de valer.")));
        });
    }

    private static void save(Context c, RamblerCustomInstructionRules.Rule r, String name, String instruction,
            Collection<String> packages, boolean combine) {
        RamblerCustomInstructionRules.upsertRule(c, new RamblerCustomInstructionRules.Rule(
                r.id, name, instruction, packages, combine, r.appendOnlyOverride, r.appContextOverride, r.stripTrailingPeriodOverride));
    }

    // ------------------------------------------------------------ Writing Tools

    private static Feature prompts() {
        return new Page("Prompts personalizados",
                "Chips próprios no painel Writing Tools do teclado. Ex.: “Resumir” com a instrução “Resuma em duas frases”.",
                (host, c) -> {
                    List<RamblerWritingToolsPrompts.SavedPrompt> saved = RamblerWritingToolsPrompts.readPrompts(c);
                    List<Row> list = new ArrayList<>();
                    for (RamblerWritingToolsPrompts.SavedPrompt p : saved)
                        list.add(nav(host, p.label, clip(p.instruction, 80) + (p.showInMainPanel ? "" : " • só no painel de edição"), promptEditor(p.id)));
                    if (list.isEmpty()) list.add(new InfoRow("Nenhum prompt salvo",
                            "Sem prompts salvos não há chips personalizados. Adicione os modelos iniciais ou crie o seu.", true));
                    List<Row> built = new ArrayList<>();
                    for (RamblerWritingToolsPrompts.BuiltInStyle s : RamblerWritingToolsPrompts.BUILT_IN_STYLES)
                        built.add(new ToggleRow(s.label, s.summary, true, RamblerWritingToolsPrompts.isBuiltInStyleVisible(c, s.key),
                                v -> RamblerWritingToolsPrompts.setBuiltInStyleVisible(c, s.key, v)));
                    String placement = RamblerWritingToolsPrompts.readMainPanelPlacement(c);
                    return List.of(
                            section("Novo", null,
                                    new CommandRow("Novo prompt", "Escreva a instrução; o nome é gerado e pode ser editado depois.", true, () ->
                                            GboardPatchesSettingsContract.showTextInputDialog(host, "Instrução", "ex.: Resuma em duas frases", "", v -> {
                                                if (v.trim().isEmpty()) return;
                                                RamblerWritingToolsPrompts.upsertPrompt(c, null, RamblerWritingToolsPrompts.deriveLabel(v), v.trim(), true);
                                                GboardPatchesSettingsContract.refresh(host);
                                            })),
                                    new CommandRow("Adicionar modelos iniciais",
                                            "Cria prompts prontos (Fix grammar, Make concise, Professional, traduções…) que aparecem como chips.", true, () -> {
                                        for (RamblerWritingToolsPrompts.StarterTemplate t : RamblerWritingToolsPrompts.STARTER_TEMPLATES)
                                            RamblerWritingToolsPrompts.upsertPrompt(c, null, t.label, t.instruction, true);
                                        GboardPatchesSettingsContract.refresh(host);
                                    })),
                            section("Prompts salvos", "Os marcados para o painel principal aparecem como chips ao lado dos estilos nativos.", list.toArray(new Row[0])),
                            section("Posição dos chips", null, new SelectorRow("Onde aparecem",
                                    "Ex.: “Após o primeiro” coloca seus chips logo depois de Proofread.",
                                    RamblerWritingToolsPrompts.placementLabel(placement), true, () ->
                                    GboardPatchesSettingsContract.showChoiceDialog(host, "Posição dos chips",
                                            new String[]{"No início", "Após o primeiro", "No final"},
                                            new String[]{RamblerWritingToolsPrompts.PLACEMENT_FIRST, RamblerWritingToolsPrompts.PLACEMENT_AFTER_FIRST,
                                                    RamblerWritingToolsPrompts.PLACEMENT_AFTER_BUILTIN}, placement, null, null,
                                            v -> { RamblerWritingToolsPrompts.writeMainPanelPlacement(c, v); GboardPatchesSettingsContract.refresh(host); }))),
                            section("Estilos nativos", "Desmarque para esconder um estilo nativo do painel.", built.toArray(new Row[0])),
                            section("Barra no painel de edição", null, toggle(c, "Prompts nos painéis",
                                    "Mostra os prompts salvos também na barra do campo “Describe your edit”.", "prompts", true)));
                });
    }

    private static Feature promptEditor(String id) {
        return new Page("Prompt", "Nome, instrução e onde aparece.", (host, c) -> {
            RamblerWritingToolsPrompts.SavedPrompt p = null;
            for (RamblerWritingToolsPrompts.SavedPrompt s : RamblerWritingToolsPrompts.readPrompts(c)) if (s.id.equals(id)) p = s;
            if (p == null) return List.of(section("Prompt", null, new InfoRow("Prompt removido", "Volte à lista.", true)));
            final RamblerWritingToolsPrompts.SavedPrompt prompt = p;
            return List.of(
                    section("Conteúdo", null,
                            new SelectorRow("Nome do chip", "Máximo de " + RamblerWritingToolsPrompts.MAX_LABEL_LENGTH + " caracteres.", prompt.label, true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Nome do chip", "ex.: Resumir", prompt.label, v -> {
                                        RamblerWritingToolsPrompts.upsertPrompt(c, prompt.id, v, prompt.instruction, prompt.showInMainPanel);
                                        GboardPatchesSettingsContract.refresh(host);
                                    })),
                            new SelectorRow("Instrução", prompt.instruction, "Editar", true, () ->
                                    GboardPatchesSettingsContract.showTextInputDialog(host, "Instrução", "o que a IA deve fazer", prompt.instruction, v -> {
                                        RamblerWritingToolsPrompts.upsertPrompt(c, prompt.id, prompt.label, v, prompt.showInMainPanel);
                                        GboardPatchesSettingsContract.refresh(host);
                                    }))),
                    section("Exibição", null, new ToggleRow("Mostrar como chip no painel principal",
                            "Ligado: aparece junto de Proofread, Rephrase etc. Desligado: só na barra do campo de edição.", true,
                            prompt.showInMainPanel, v -> RamblerWritingToolsPrompts.setPromptInMainPanel(c, prompt.id, v))),
                    section("Remoção", null, new DangerRow("Excluir prompt", "Remove este prompt.", true,
                            () -> { RamblerWritingToolsPrompts.deletePrompt(c, prompt.id); GboardPatchesSettingsContract.refresh(host); },
                            "Excluir prompt?", "O chip desaparecerá do painel.")));
        });
    }

    private static Feature diagnostics() {
        return new Page("Diagnóstico do Writing Tools",
                "Mostra o que o patch conseguiu instalar neste APK. Falha aqui é de integração local, não do modelo remoto.",
                (host, c) -> List.of(
                        section("Hooks nativos", "“Instalado” significa que o patch encontrou e alterou o ponto nativo; não prova que a tela funciona.",
                                new DetailRow("Painel principal (chips personalizados)", WritingBindings.HOOK_MAIN_PANEL ? "Instalado" : "NÃO instalado — chips não podem aparecer", true),
                                new DetailRow("Painel de edição (Describe your edit)", WritingBindings.HOOK_PROMPT_PANEL ? "Instalado" : "NÃO instalado", true),
                                new DetailRow("Prompt enviado ao servidor", WritingBindings.HOOK_SERVER_PROMPT ? "Instalado" : "NÃO instalado — instruções não chegam ao modelo", true),
                                new DetailRow("Recuperação de rascunhos", WritingBindings.HOOK_DRAFT_RECOVERY + " ponto(s)", true)),
                        section("Estado local", null,
                                new DetailRow("Prompts salvos", Integer.toString(RamblerWritingToolsPrompts.readPrompts(c).size()), true),
                                new DetailRow("Prompts no painel principal", Integer.toString(RamblerWritingToolsPrompts.readMainPanelPrompts(c).size()), true),
                                new DetailRow("Chips personalizados ativos", RamblerEnhancementsSettings.enabled("prompts", true) ? "Sim" : "Não", true),
                                toggle(c, "Modo diagnóstico sintético",
                                        "Opt-in para depuração com texto sintético; por padrão nenhum texto do usuário é registrado em log.",
                                        "wt_diag", false)),
                        section("Teste guiado", null, new DetailRow("Como testar",
                                "1) Prompts personalizados → Adicionar modelos iniciais.\n"
                                        + "2) Force-stop no Gboard e abra um app com campo de texto.\n"
                                        + "3) Digite “vc podia me mandar isso amanha pq to atrasado”, selecione o texto e abra Writing Tools.\n"
                                        + "Aprovado se: o painel mostra Fix grammar, Make concise, Professional etc. ao lado dos estilos nativos.\n"
                                        + "4) Toque em Fix grammar. Aprovado se um resultado aparece em até ~15 s e contém “você” e “amanhã” com ortografia corrigida.\n"
                                        + "Se (3) falhar com hook instalado, anote a linha de log “Rambler”; se o hook estiver NÃO instalado, o problema é de binding do patch.", true))));
    }
}
