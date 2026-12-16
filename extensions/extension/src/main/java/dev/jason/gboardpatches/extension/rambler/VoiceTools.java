package dev.jason.gboardpatches.extension.rambler;

import android.app.AlertDialog;
import android.content.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import static dev.jason.gboardpatches.extension.rambler.RamblerEnhancementsSettings.*;

public final class VoiceTools {
    private static void menu(Context c, String title, List<String> labels, Consumer<Integer> choose) {
        new AlertDialog.Builder(c).setTitle(title).setItems(labels.toArray(new String[0]),
                (d,i) -> choose.accept(i)).setNegativeButton("Fechar",null).show();
    }
    private static void msg(Context c, String s) { Toast.makeText(c,s,Toast.LENGTH_SHORT).show(); }
    private static void edit(Context c, String title, String initial, Consumer<String> save) {
        EditText input = new EditText(c);
        input.setText(initial);
        input.selectAll();
        new AlertDialog.Builder(c).setTitle(title).setView(input)
                .setPositiveButton("Salvar",(d,i) -> save.accept(input.getText().toString().trim()))
                .setNegativeButton("Cancelar",null).show();
    }
    private static void options(Context c,String title,String[] labels,String[] names,boolean[] defaults) {
        boolean[] selected = defaults.clone();
        for(int i=0;i<names.length;i++) selected[i]=enabled(names[i],defaults[i]);
        new AlertDialog.Builder(c).setTitle(title).setMultiChoiceItems(labels,selected,null)
                .setPositiveButton("Salvar",(d,i) -> {
                    SharedPreferences.Editor e=preferencesOrNull(c).edit();
                    for(int j=0;j<names.length;j++) e.putBoolean(key(names[j]),selected[j]);
                    e.apply();
                }).setNegativeButton("Cancelar",null).show();
    }
    private static void field(Context c,String title,String name) {
        edit(c,title,value(name),s -> {
            if(name.equals("minutes") || name.equals("days")) {
                try {
                    long v=Long.parseLong(s);
                    if(v<0 || (name.equals("days") && v==0) || v>Long.MAX_VALUE/60) throw new NumberFormatException();
                } catch(NumberFormatException ex) { msg(c,"Valor inválido"); return; }
            }
            preferencesOrNull(c).edit().putString(key(name),s).apply();
            if(name.equals("days")) VoiceHistory.page(c,"",Long.MAX_VALUE,rows -> {});
        });
    }
    public static void open(Context c) {
        menu(c,"Produtividade • Rambler",Arrays.asList("Histórico e correções","Dicionário pessoal","Estatísticas",
                "Atalhos de voz","Localizar e substituir","Comandos por aplicativo","Instruções por aplicativo",
                "Instrução global","Contexto • excluir aplicativos","Edição e reconhecimento","Modo de ditado • "+mode(),
                "Duração máxima • "+(number("minutes",0)==0?"nativa":number("minutes",0)+" min"),
                "Histórico • "+number("days",1)+" dia(s)","Writing Tools"),i -> {
            switch(i) {
                case 0: history(c,"",Long.MAX_VALUE); break;
                case 1: dictionary(c); break;
                case 2:
                    RamblerDictationStats.StatsSnapshot s=RamblerDictationStats.readSnapshot(c);
                    new AlertDialog.Builder(c).setTitle("Ditados inseridos").setMessage(
                            s.totalWords+" palavras em "+s.totalSessions+" sessões\n"+s.averageWpm()+" palavras/min\n"+
                            s.averageLatencyMs()+" ms de latência média\n"+s.estimatedTimeSavedMs(40)/1000+" s poupados (40 palavras/min)")
                            .setPositiveButton("OK",null).show(); break;
                case 3: case 4: rules(c,i==3); break;
                case 5:
                    String[] labels={"Enviar • pacotes autorizados","Enviar • sufixos","Pesquisar • pacotes autorizados",
                            "Pesquisar • sufixos","Pesquisa automática • pacotes"};
                    menu(c,"Separe por vírgula",Arrays.asList(labels),j -> field(c,labels[j],
                            new String[]{"Send","sendWords","Search","searchWords","Auto"}[j])); break;
                case 6: instructions(c); break;
                case 7: edit(c,"Instrução global",RamblerMuseStatsBridge.readCustomInstruction(c),v -> {
                    if(!RamblerMuseStatsBridge.writeCustomInstruction(c,v)) msg(c,"Não foi possível gravar");
                }); break;
                case 8: field(c,"Pacotes separados por vírgula","exclude"); break;
                case 9: options(c,"Edição e reconhecimento",
                    new String[]{"Histórico local","Estatísticas","Resselecionar edição","Recuperar áudio em falha de rede","Contexto do aplicativo",
                    "Menu extra na barra do Rambler","Preservar texto reescrito ao reverter",
                    "Remover ponto final","Remover ponto em buscas","Prompts nos painéis"},
                    new String[]{"history","stats","reselect","retry","context","overflow","preserve","period","smart","prompts"},
                    new boolean[]{true,true,false,true,false,false,false,false,true,true}); break;
                case 10: menu(c,"Modo de ditado",Arrays.asList("Cursor e seleção","Somente acrescentar","Nativo"),j ->
                    preferencesOrNull(c).edit().putString(key("mode"),new String[]{"cursor","append","native"}[j]).apply()); break;
                case 11: field(c,"Minutos • 0 usa a duração nativa","minutes"); break;
                case 12: field(c,"Retenção em dias","days"); break;
                case 13: prompts(c); break;
            }
        });
    }
    public static void prompts(Context c) {
        List<String> items=new ArrayList<>(Arrays.asList("Novo prompt","Estilos visíveis","Posição dos prompts"));
        List<RamblerWritingToolsPrompts.SavedPrompt> saved=RamblerWritingToolsPrompts.readPrompts(c);
        for(var p:saved) items.add(p.label);
        menu(c,"Writing Tools",items,i -> {
            if(i==1) {
                var styles=RamblerWritingToolsPrompts.BUILT_IN_STYLES;
                boolean[] visible=new boolean[styles.size()];
                String[] labels=new String[styles.size()];
                for(int j=0;j<styles.size();j++) {
                    labels[j]=styles.get(j).label;
                    visible[j]=RamblerWritingToolsPrompts.isBuiltInStyleVisible(c,styles.get(j).key);
                }
                new AlertDialog.Builder(c).setTitle("Estilos visíveis").setMultiChoiceItems(labels,visible,null)
                    .setPositiveButton("Salvar",(d,k)->{
                        Set<String> hidden=new HashSet<>();
                        for(int j=0;j<styles.size();j++) if(!visible[j]) hidden.add(styles.get(j).key);
                        RamblerWritingToolsPrompts.writeHiddenBuiltInStyles(c,hidden);
                    }).show();
            } else if(i==2) menu(c,"Posição",Arrays.asList("Início","Após o primeiro","Final"),
                    j->RamblerWritingToolsPrompts.writeMainPanelPlacement(c,new String[]{"first","after_first","after_builtin"}[j]));
            else if(i==0) edit(c,"Instrução","",v->RamblerWritingToolsPrompts.upsertPrompt(c,null,
                    RamblerWritingToolsPrompts.deriveLabel(v),v,true));
            else {
                var p=saved.get(i-3);
                menu(c,p.label,Arrays.asList("Editar",p.showInMainPanel?"Ocultar no painel principal":"Mostrar nos dois painéis","Excluir"),j->{
                    if(j==0) edit(c,"Instrução",p.instruction,v->RamblerWritingToolsPrompts.upsertPrompt(c,p.id,p.label,v,p.showInMainPanel));
                    if(j==1) RamblerWritingToolsPrompts.setPromptInMainPanel(c,p.id,!p.showInMainPanel);
                    if(j==2) RamblerWritingToolsPrompts.deletePrompt(c,p.id);
                });
            }
        });
    }
    /** Multi-select of launcher apps (readable name + package); manual entry stays as fallback. */
    private static void pickApps(Context c, Set<String> selected, String title, java.util.function.Consumer<Set<String>> done) {
        android.content.pm.PackageManager pm=c.getPackageManager();
        android.content.Intent main=new android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        java.util.TreeMap<String,String> byLabel=new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        try {
            for(android.content.pm.ResolveInfo r:pm.queryIntentActivities(main,0)) {
                String pkg=r.activityInfo.packageName;
                byLabel.put(String.valueOf(r.loadLabel(pm))+" ("+pkg+")",pkg);
            }
        } catch(Throwable ignored) { }
        for(String pkg:selected) if(!byLabel.containsValue(pkg)) byLabel.put(pkg,pkg);
        final List<String> labels=new ArrayList<>(byLabel.keySet());
        final List<String> pkgs=new ArrayList<>();
        for(String l:labels) pkgs.add(byLabel.get(l));
        final boolean[] on=new boolean[pkgs.size()];
        for(int j=0;j<on.length;j++) on[j]=selected.contains(pkgs.get(j));
        new android.app.AlertDialog.Builder(c).setTitle(title)
                .setMultiChoiceItems(labels.toArray(new String[0]),on,(d,j,v)->on[j]=v)
                .setPositiveButton("Salvar",(d,k)->{
                    Set<String> out=new java.util.LinkedHashSet<>();
                    for(int j=0;j<on.length;j++) if(on[j]) out.add(pkgs.get(j));
                    done.accept(out);
                })
                .setNeutralButton("Digitar pacote",(d,k)->edit(c,"Pacotes separados por vírgula",String.join(",",selected),v->{
                    Set<String> out=new java.util.LinkedHashSet<>();
                    for(String part:v.split(",")) if(!part.trim().isEmpty()) out.add(part.trim());
                    done.accept(out);
                }))
                .setNegativeButton("Cancelar",null).show();
    }
    private static void instructions(Context c) {
        List<String> names=new ArrayList<>(Arrays.asList("Nova regra","Excluir pacotes da instrução global"));
        var rules=RamblerCustomInstructionRules.readRules(c);
        for(var r:rules) names.add(r.name+" • "+r.instruction);
        menu(c,"Instruções",names,i->{
            if(i==0) pickApps(c,Collections.emptySet(),"Aplicativos da regra",apps->{
                if(apps.isEmpty()) return;
                String app=apps.iterator().next();
                menu(c,apps.size()==1?app:apps.size()+" aplicativos",Arrays.asList("Combinar","Substituir"),j->edit(c,"Instrução","",v->
                    RamblerCustomInstructionRules.upsertRule(c,new RamblerCustomInstructionRules.Rule(
                        apps.size()==1?app:null,apps.size()==1?app:apps.size()+" aplicativos",v,apps,j==0))));
            });
            else if(i==1) pickApps(c,new HashSet<>(RamblerCustomInstructionRules.readDisabledApps(c)),
                    "Excluir da instrução global",apps->RamblerCustomInstructionRules.writeDisabledApps(c,new ArrayList<>(apps)));
            else menu(c,names.get(i),Collections.singletonList("Excluir"),j->RamblerCustomInstructionRules.deleteRule(c,rules.get(i-2).id));
        });
    }
    private static void dictionary(Context c) {
        List<String> words=RamblerMuseStatsBridge.readWords(c);
        List<String> labels=new ArrayList<>(Collections.singletonList("Adicionar nomes"));
        if(words!=null) labels.addAll(words);
        menu(c,"Dicionário pessoal",labels,i->{
            if(i==0) edit(c,"Um nome por linha","",v->{
                if(!RamblerMuseStatsBridge.addWords(c,RamblerMuseStatsBridge.parseWordList(v))) msg(c,"Falha ao gravar no dicionário");
            });
            else menu(c,labels.get(i),Collections.singletonList("Remover"),j->RamblerMuseStatsBridge.removeWord(c,labels.get(i)));
        });
    }
    private static void rules(Context c,boolean snippet) {
        List<String> labels=new ArrayList<>(Collections.singletonList("Adicionar"));
        List<String> ids=new ArrayList<>();
        if(snippet) for(var r:RamblerTextPipeline.readSnippets(c)) { labels.add(r.trigger+" → "+r.expansion); ids.add(r.id); }
        else for(var r:RamblerTextPipeline.readReplaceRules(c)) { labels.add(r.find+" → "+r.replace); ids.add(r.id); }
        menu(c,snippet?"Atalhos":"Substituições",labels,i->{
            if(i==0) edit(c,"Expressão","",a->{ if(!a.isEmpty()) edit(c,"Substituir por","",b->{
                if(snippet) RamblerTextPipeline.upsertSnippet(c,new RamblerTextPipeline.SnippetRule(null,a,b,true));
                else replace(c,a,b);
            }); });
            else menu(c,labels.get(i),Collections.singletonList("Excluir"),j->{
                if(snippet) RamblerTextPipeline.deleteSnippet(c,ids.get(i-1));
                else RamblerTextPipeline.deleteReplaceRule(c,ids.get(i-1));
            });
        });
    }
    private static void replace(Context c,String a,String b) {
        RamblerTextPipeline.upsertReplaceRule(c,new RamblerTextPipeline.ReplaceRule(null,a,b,false,false,Collections.emptyList(),true));
    }
    private static void history(Context c,String q,long before) {
        VoiceHistory.page(c,q,before,rows->{
            List<String> labels=new ArrayList<>(Arrays.asList("Pesquisar","Apagar tudo"));
            for(var e:rows) labels.add(android.text.format.DateFormat.format("dd/MM/yyyy HH:mm",e.time)+" • "+e.app+"\n"+e.text);
            if(rows.size()==40) labels.add("Mais antigos");
            menu(c,"Histórico",labels,i->{
                if(i==0) { edit(c,"Buscar texto ou app",q,v->history(c,v,Long.MAX_VALUE)); return; }
                if(i==1) { menu(c,"Apagar todo o histórico?",Collections.singletonList("Apagar"),j->VoiceHistory.remove(c,0)); return; }
                if(i-2==rows.size()) { history(c,q,rows.get(rows.size()-1).id); return; }
                var e=rows.get(i-2);
                menu(c,e.app,Arrays.asList("Corrigir e aprender","Copiar","Excluir"),j->{
                    if(j==1) c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Rambler",e.text));
                    if(j==2) VoiceHistory.remove(c,e.id);
                    if(j!=0) { history(c,q,before); return; }
                    EditText input=new EditText(c); input.setText(e.text);
                    new AlertDialog.Builder(c).setTitle("Selecione o trecho incorreto").setView(input)
                        .setPositiveButton("Corrigir",(d,k)->{
                            int a=input.getSelectionStart(),b=input.getSelectionEnd();
                            if(a<0 || b<=a) { history(c,q,before); return; }
                            String from=input.getText().subSequence(a,b).toString();
                            edit(c,"Correção",from,to->menu(c,to,Arrays.asList("Dicionário","Substituição","Ambos"),m->{
                                if(m!=1 && !RamblerMuseStatsBridge.addWords(c,Collections.singleton(to))) msg(c,"Falha no dicionário");
                                if(m!=0) replace(c,from,to);
                                history(c,q,before);
                            }));
                        }).show();
                });
            });
        });
    }
}
